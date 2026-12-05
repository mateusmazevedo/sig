package br.com.aetos.sig.assinatura;

import br.com.aetos.sig.processo.Processo;
import br.com.aetos.sig.processo.ProcessoRepository;
import br.com.aetos.sig.risco.AvaliacaoDeRisco;
import br.com.aetos.sig.risco.EscudoDeRiscoService;
import br.com.aetos.sig.risco.NivelRisco;
import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import br.com.aetos.sig.shared.error.RegraNegocioException;
import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import br.com.aetos.sig.shared.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Maquina de estados do lote de assinatura (Pilar 3, Fase D).
 *
 *   criar()     -> AGUARDANDO_AUTORIZACAO   (todos na fila de assinatura, hash presente, sem vaga ocupada,
 *                                            e nenhum VERMELHO no Escudo. Um problema recusa o lote inteiro.)
 *   autorizar() -> AUTORIZADO               (revalida CADA item antes de qualquer assinatura: versao, hash,
 *                                            fila e Escudo. Quem mudou no meio do caminho e EJETADO: FALHA + motivo.
 *                                            Lote sem nenhum item valido vira CANCELADO.)
 *
 * Por que revalidar na autorizacao e nao so na criacao: o lote pode esperar a autorizacao do Gov.br por
 * horas. Qualquer mudanca nesse intervalo (outra versao do documento, devolucao, risco novo) tem de ser
 * pega ANTES de o pacote ser pedido ao Gov.br. O processo e travado (FOR UPDATE) durante a conferencia.
 *
 * Quem garante que nada se assina duas vezes e o banco (uq_assinatura_versao_ativa). Este service so
 * traduz o conflito em uma resposta clara.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LoteAssinaturaService {

    static final String FILA_ASSINATURA = "AGUARDANDO_ASSINATURA";
    static final String AGUARDANDO = "AGUARDANDO_AUTORIZACAO";
    static final String AUTORIZADO = "AUTORIZADO";
    static final String CANCELADO = "CANCELADO";
    static final int MAX_ITENS = 50;
    private static final Set<String> PAPEIS_QUE_ASSINAM = Set.of("PREFEITO", UsuarioAutenticado.MASTER);

    /** Um problema encontrado na criacao: o processo e o motivo (codigo estavel para a tela). */
    record Problema(UUID processoId, String numero, String motivo) {
        Map<String, Object> comoMapa() {
            return Map.of("processoId", processoId, "numero", numero == null ? "" : numero, "motivo", motivo);
        }
    }

    private record ItemRef(UUID processoId, int versao, String hash) {}

    private record Cabecalho(UUID id, String estado, Instant criadoEm, Instant autorizadoEm, int totalItens) {}

    private final ProcessoRepository processos;
    private final EscudoDeRiscoService escudo;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final br.com.aetos.sig.auditoria.AuditoriaService auditoria;

    @Transactional
    public AssinaturaDto.Resumo criar(List<UUID> processoIds) {
        UsuarioAutenticado ator = exigirQuemAssina();
        List<UUID> ids = processoIds.stream().distinct().toList();
        if (ids.isEmpty() || ids.size() > MAX_ITENS) {
            throw RegraNegocioException.of("LOTE_TAMANHO_INVALIDO", "Um lote tem de 1 a " + MAX_ITENS + " processos");
        }

        List<Problema> problemas = new ArrayList<>();
        List<Processo> validos = new ArrayList<>();
        for (UUID id : ids) {
            Optional<Processo> encontrado = processos.findByIdParaAtualizar(id);   // FOR UPDATE: sem corrida com a mesa
            if (encontrado.isEmpty()) {
                problemas.add(new Problema(id, null, "NAO_ENCONTRADO"));
                continue;
            }
            Processo p = encontrado.get();
            String motivo = motivoDeRecusaNaCriacao(p);
            if (motivo == null) validos.add(p);
            else problemas.add(new Problema(id, p.getNumero(), motivo));
        }
        if (!problemas.isEmpty()) throw recusado(problemas);

        UUID tenant = TenantContext.require();
        UUID loteId = jdbc.queryForObject(
                "INSERT INTO assinatura_lote (tenant_id, autor_usuario_id, total_itens) VALUES (?, ?, ?) RETURNING id",
                UUID.class, tenant, ator.id(), validos.size());

        for (Processo p : validos) {
            try {
                jdbc.update("""
                        INSERT INTO assinatura (tenant_id, lote_id, processo_id, versao_documento, hash_documento)
                        VALUES (?, ?, ?, ?, ?)
                        """, tenant, loteId, p.getId(), p.getVersaoDocumento(), p.getHashDocumento());
            } catch (DuplicateKeyException e) {
                // corrida: outro lote pegou (processo, versao) entre a checagem e o INSERT. Desfaz tudo.
                throw recusado(List.of(new Problema(p.getId(), p.getNumero(), "JA_EM_LOTE")));
            }
            auditoria.registrar(br.com.aetos.sig.auditoria.AuditoriaService.ASSINATURA_LOTE_CRIADO, "PROCESSO", p.getId(),
                    "Incluído no lote " + loteId + " (documento v" + p.getVersaoDocumento() + ", hash " + p.getHashDocumento() + ")");
        }
        return consultar(loteId);
    }

    /**
     * Conferencia que precede a assinatura. Hoje e chamada pelo endpoint local; com o Gov.br, sera chamada pelo
     * callback de autorizacao, e so depois o GovBrAssinaturaClient recebe os itens.
     */
    @Transactional
    public AssinaturaDto.Resumo autorizar(UUID loteId) {
        exigirQuemAssina();
        String estado = jdbc.query("SELECT estado FROM assinatura_lote WHERE id = ? FOR UPDATE",
                        (rs, i) -> rs.getString(1), loteId)
                .stream().findFirst()
                .orElseThrow(() -> new RecursoNaoEncontradoException("Lote de assinatura", loteId));
        if (!AGUARDANDO.equals(estado)) {
            throw RegraNegocioException.of("LOTE_NAO_AGUARDA_AUTORIZACAO",
                    "O lote esta em " + estado + "; so lotes AGUARDANDO_AUTORIZACAO podem ser autorizados");
        }

        List<ItemRef> pendentes = jdbc.query("""
                        SELECT processo_id, versao_documento, hash_documento
                          FROM assinatura WHERE lote_id = ? AND estado = 'PENDENTE' ORDER BY processo_id
                        """,
                (rs, i) -> new ItemRef(rs.getObject(1, UUID.class), rs.getInt(2), rs.getString(3).trim()), loteId);

        for (ItemRef item : pendentes) {
            Processo p = processos.findByIdParaAtualizar(item.processoId()).orElse(null);
            String motivo = motivoDeEjecao(p, item);
            if (motivo != null) {
                jdbc.update("UPDATE assinatura SET estado = 'FALHA', motivo = ? "
                        + "WHERE lote_id = ? AND processo_id = ? AND estado = 'PENDENTE'",
                        motivo, loteId, item.processoId());
            }
            auditoria.registrar(br.com.aetos.sig.auditoria.AuditoriaService.ASSINATURA_LOTE_AUTORIZADO, "PROCESSO",
                    item.processoId(), motivo == null ? "Lote " + loteId + " autorizado (documento v" + item.versao() + ")"
                            : "Lote " + loteId + ": item ejetado na autorização (" + motivo + ")");
        }

        Integer restantes = jdbc.queryForObject(
                "SELECT count(*) FROM assinatura WHERE lote_id = ? AND estado = 'PENDENTE'", Integer.class, loteId);
        if (restantes == null || restantes == 0) {
            jdbc.update("UPDATE assinatura_lote SET estado = ? WHERE id = ?", CANCELADO, loteId);
        } else {
            jdbc.update("UPDATE assinatura_lote SET estado = ?, autorizado_em = ? WHERE id = ?",
                    AUTORIZADO, Timestamp.from(clock.instant()), loteId);
        }
        return consultar(loteId);
    }

    @Transactional(readOnly = true)
    public AssinaturaDto.Resumo consultar(UUID loteId) {
        Cabecalho c = jdbc.query("""
                        SELECT id, estado, criado_em, autorizado_em, total_itens FROM assinatura_lote WHERE id = ?
                        """,
                (rs, i) -> new Cabecalho(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getTimestamp(3).toInstant(),
                        rs.getTimestamp(4) == null ? null : rs.getTimestamp(4).toInstant(), rs.getInt(5)),
                loteId).stream().findFirst()
                .orElseThrow(() -> new RecursoNaoEncontradoException("Lote de assinatura", loteId));

        List<AssinaturaDto.Item> itens = jdbc.query("""
                        SELECT a.processo_id, p.numero, a.versao_documento, a.hash_documento, a.estado, a.motivo
                          FROM assinatura a
                          JOIN processo p ON p.tenant_id = a.tenant_id AND p.id = a.processo_id
                         WHERE a.lote_id = ?
                         ORDER BY p.numero
                        """,
                (rs, i) -> new AssinaturaDto.Item(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3),
                        rs.getString(4).trim(), rs.getString(5), rs.getString(6)), loteId);

        return new AssinaturaDto.Resumo(c.id(), c.estado(), c.criadoEm(), c.autorizadoEm(), c.totalItens(), itens);
    }

    /** Motivo que recusa o processo NA CRIACAO do lote, ou null se ele pode entrar. */
    private String motivoDeRecusaNaCriacao(Processo p) {
        if (!FILA_ASSINATURA.equals(p.getStatusAtual())) return "FORA_DA_FILA";
        if (p.getHashDocumento() == null) return "SEM_HASH";
        if (vagaOcupada(p.getId(), p.getVersaoDocumento())) return "JA_EM_LOTE";
        if (escudo.avaliar(p).nivel() == NivelRisco.VERMELHO) return "RISCO_VERMELHO";
        return null;
    }

    /** Motivo que EJETA o item na autorizacao (o processo mudou desde a criacao), ou null se continua valido. */
    private String motivoDeEjecao(Processo p, ItemRef item) {
        if (p == null) return "NAO_ENCONTRADO";
        if (!FILA_ASSINATURA.equals(p.getStatusAtual())) return "FORA_DA_FILA";
        if (p.getVersaoDocumento() != item.versao() || !Objects.equals(item.hash(), p.getHashDocumento())) {
            return "DOCUMENTO_ALTERADO";
        }
        AvaliacaoDeRisco risco = escudo.avaliar(p);
        if (risco.nivel() == NivelRisco.VERMELHO) return "RISCO_VERMELHO";
        return null;
    }

    private boolean vagaOcupada(UUID processoId, int versao) {
        Integer n = jdbc.queryForObject("""
                SELECT count(*) FROM assinatura
                 WHERE processo_id = ? AND versao_documento = ? AND estado IN ('PENDENTE', 'ASSINADO')
                """, Integer.class, processoId, versao);
        return n != null && n > 0;
    }

    private static RegraNegocioException recusado(List<Problema> problemas) {
        List<Map<String, Object>> itens = problemas.stream().map(Problema::comoMapa).toList();
        return new RegraNegocioException("LOTE_RECUSADO",
                "O lote nao pode ser criado: " + problemas.size() + " processo(s) nao atendem a regra",
                Map.of("itens", itens));
    }

    private static UsuarioAutenticado exigirQuemAssina() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        UsuarioAutenticado ator = auth instanceof JwtAuthenticationToken jwt
                ? UsuarioAutenticado.from(jwt.getToken()) : null;
        if (ator == null || ator.id() == null || ator.papeis().stream().noneMatch(PAPEIS_QUE_ASSINAM::contains)) {
            throw new AccessDeniedException("Somente o Prefeito (ou o master da plataforma) assina em lote");
        }
        return ator;
    }
}
