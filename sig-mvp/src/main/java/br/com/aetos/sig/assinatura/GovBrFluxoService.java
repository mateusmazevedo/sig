package br.com.aetos.sig.assinatura;

import br.com.aetos.sig.auditoria.AuditoriaService;
import br.com.aetos.sig.processo.ProcessoService;
import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import br.com.aetos.sig.shared.error.RegraNegocioException;
import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import br.com.aetos.sig.shared.tenant.TenantCatalogoRepository;
import br.com.aetos.sig.shared.tenant.TenantContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.cert.X509Certificate;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Assinatura ICP-Brasil de ponta a ponta (Gov.br), em duas portas:
 *
 *  1. {@link #iniciar}: o gestor escolhe um lote AGUARDANDO_AUTORIZACAO e recebe a URL do Gov.br; o state assinado
 *     fica amarrado ao municipio E ao lote.
 *  2. {@link #consolidar}: no retorno (code + state), confere o state, troca o code, AUTORIZA o lote (revalida cada
 *     item), envia ao Gov.br o hash de cada documento e, para cada pacote PKCS#7 devolvido, so aceita se o
 *     {@link ValidadorCadeiaIcpBrasil} aprovar (assinatura confere com o hash enfileirado + cadeia ICP-Brasil).
 *     Aprovado: item ASSINADO (pacote guardado), processo tramita ASSINAR -> ASSINADO e o evento
 *     ASSINATURA_ICP_BRASIL entra na auditoria. Reprovado: item FALHA com o codigo do motivo (ASSINATURA_FALHOU).
 *
 * Transacoes separadas de proposito: a chamada ao Gov.br NAO fica dentro de transacao do banco (nem segura lock de
 * processo), e cada item tem a sua, para que um pacote ruim nao derrube os bons. Falha do Gov.br no envio:
 * os itens viram FALHA (GOVBR_FALHA_ENVIO), o lote encerra CONCLUIDO_COM_FALHAS e o processo continua na fila para
 * uma nova tentativa com outro lote. O code do OAuth e de uso unico; o state, uma vez consolidado o lote, nao serve
 * de novo (o lote deixa de aguardar). O token do Gov.br vive so nesta chamada: nunca e gravado nem logado.
 */
@Service
public class GovBrFluxoService {

    private static final String AGUARDANDO = "AGUARDANDO_AUTORIZACAO";

    private final GovBrProperties propriedades;
    private final GovBrEstadoOAuth estado;
    private final GovBrOAuthClient oauth;
    private final GovBrAssinaturaClient assinaturaClient;
    private final ValidadorCadeiaIcpBrasil validador;
    private final LoteAssinaturaService lotes;
    private final ProcessoService processos;
    private final AuditoriaService auditoria;
    private final TenantCatalogoRepository tenants;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;

    public GovBrFluxoService(GovBrProperties propriedades, GovBrEstadoOAuth estado, GovBrOAuthClient oauth,
                             GovBrAssinaturaClient assinaturaClient, ValidadorCadeiaIcpBrasil validador,
                             LoteAssinaturaService lotes, ProcessoService processos, AuditoriaService auditoria,
                             TenantCatalogoRepository tenants, JdbcTemplate jdbc, TransactionTemplate tx, Clock clock) {
        this.propriedades = propriedades;
        this.estado = estado;
        this.oauth = oauth;
        this.assinaturaClient = assinaturaClient;
        this.validador = validador;
        this.lotes = lotes;
        this.processos = processos;
        this.auditoria = auditoria;
        this.tenants = tenants;
        this.jdbc = jdbc;
        this.tx = tx;
        this.clock = clock;
    }

    /** A tela decide o caminho: com o Gov.br pronto segue o fluxo ICP; sem ele, o lote local. */
    public boolean disponivel() {
        return propriedades.assinaturaConfigurada();
    }

    /** @return a authorization_uri do Gov.br para o lote */
    public String iniciar(UUID loteId) {
        UsuarioAutenticado ator = LoteAssinaturaService.exigirQuemAssina();
        exigirConfigurado();
        conferirLote(loteId, ator);
        String subdominio = subdominioAtual();
        return oauth.urlAutorizacao(subdominio, estado.gerar(subdominio, loteId));
    }

    public AssinaturaDto.Resumo consolidar(String code, String state) {
        UsuarioAutenticado ator = LoteAssinaturaService.exigirQuemAssina();
        exigirConfigurado();
        GovBrEstadoOAuth.Estado e = estado.validar(state);
        if (e.loteId() == null) throw new AccessDeniedException("estado OAuth sem lote de assinatura");
        String subdominio = subdominioAtual();
        if (!subdominio.equals(e.subdominio())) throw new AccessDeniedException("estado OAuth de outro municipio");
        UUID loteId = e.loteId();
        conferirLote(loteId, ator);

        GovBrOAuthClient.TokenGovBr token = oauth.trocarCodigo(subdominio, code);   // GovBrFalhaException (502) se recusar
        lotes.autorizar(loteId);                                                    // revalida; ejeta quem mudou

        List<Pendente> pendentes = tx.execute(s -> jdbc.query("""
                SELECT processo_id, hash_documento, versao_documento FROM assinatura
                 WHERE lote_id = ? AND estado = 'PENDENTE' ORDER BY processo_id""",
                (rs, i) -> new Pendente(rs.getObject(1, UUID.class), rs.getString(2).trim(), rs.getInt(3)), loteId));
        if (pendentes.isEmpty()) {
            return lotes.consultar(loteId);   // todos ejetados: o lote ja foi cancelado na autorizacao
        }

        GovBrAssinaturaClient.ResultadoLote resultado;
        try {
            resultado = assinaturaClient.enviarLote(subdominio, loteId,
                    pendentes.stream().map(p -> new GovBrAssinaturaClient.ItemEnvio(p.processoId().toString(), p.hash())).toList(),
                    token.accessToken());
        } catch (RuntimeException falha) {
            pendentes.forEach(p -> falhar(loteId, p, "GOVBR_FALHA_ENVIO"));
            concluir(loteId);
            throw falha;
        }

        Map<String, byte[]> pacotes = resultado.itens().stream()
                .collect(Collectors.toMap(GovBrAssinaturaClient.ItemAssinado::referencia, GovBrAssinaturaClient.ItemAssinado::pacotePkcs7, (a, b) -> a));
        for (Pendente p : pendentes) {
            byte[] pacote = pacotes.get(p.processoId().toString());
            if (pacote == null) {
                falhar(loteId, p, "SEM_PACOTE");
                continue;
            }
            try {
                tx.executeWithoutResult(s -> aceitar(loteId, p, pacote, resultado.idLote()));
            } catch (RuntimeException rejeitado) {
                falhar(loteId, p, motivoDe(rejeitado));
            }
        }
        concluir(loteId);
        return lotes.consultar(loteId);
    }

    // ------------------------------------------------------------------ passos

    /** Valida o pacote; so se passar grava ASSINADO, tramita o processo e audita. Tudo ou nada (uma transacao). */
    private void aceitar(UUID loteId, Pendente p, byte[] pacote, String idLoteGovBr) {
        // assinatura destacada: o conteudo assinado e o SHA-256 (32 bytes) do documento na versao enfileirada
        X509Certificate assinante = validador.validar(pacote, HexFormat.of().parseHex(p.hash()));
        int n = jdbc.update("""
                UPDATE assinatura SET estado = 'ASSINADO', pacote_pkcs7 = ?, assinado_em = ?
                 WHERE lote_id = ? AND processo_id = ? AND estado = 'PENDENTE'""",
                pacote, Timestamp.from(clock.instant()), loteId, p.processoId());
        if (n != 1) throw RegraNegocioException.of("ITEM_NAO_PENDENTE", "O item deixou de estar pendente");
        processos.tramitar(p.processoId(), "ASSINAR");   // AGUARDANDO_ASSINATURA -> ASSINADO (papel do Prefeito/master)
        auditoria.registrar(AuditoriaService.ASSINATURA_ICP_BRASIL, "PROCESSO", p.processoId(),
                "Assinado com certificado ICP-Brasil · " + assinante.getSubjectX500Principal().getName()
                        + " · documento v" + p.versao() + " sha256 " + p.hash() + " · lote " + loteId
                        + (idLoteGovBr == null ? "" : " · Gov.br " + idLoteGovBr));
    }

    private void falhar(UUID loteId, Pendente p, String motivo) {
        String m = motivo.length() > 120 ? motivo.substring(0, 120) : motivo;
        tx.executeWithoutResult(s -> {
            jdbc.update("UPDATE assinatura SET estado = 'FALHA', motivo = ? WHERE lote_id = ? AND processo_id = ? AND estado = 'PENDENTE'",
                    m, loteId, p.processoId());
            auditoria.registrar(AuditoriaService.ASSINATURA_FALHOU, "PROCESSO", p.processoId(),
                    "Assinatura não concluída (" + m + ") · lote " + loteId + " · documento v" + p.versao());
        });
    }

    /** Fecha o lote: CONCLUIDO se todos os itens assinaram; senao CONCLUIDO_COM_FALHAS. */
    private void concluir(UUID loteId) {
        tx.executeWithoutResult(s -> {
            Integer ruins = jdbc.queryForObject("SELECT count(*) FROM assinatura WHERE lote_id = ? AND estado <> 'ASSINADO'", Integer.class, loteId);
            jdbc.update("UPDATE assinatura_lote SET estado = ?, concluido_em = ? WHERE id = ? AND estado = 'AUTORIZADO'",
                    ruins != null && ruins > 0 ? "CONCLUIDO_COM_FALHAS" : "CONCLUIDO", Timestamp.from(clock.instant()), loteId);
        });
    }

    private static String motivoDe(RuntimeException e) {
        return e instanceof RegraNegocioException r ? r.getCodigo() : "ERRO_NA_CONSOLIDACAO";
    }

    /** O lote existe neste municipio (RLS), e do signatario (ou o master) e ainda aguarda autorizacao. */
    private void conferirLote(UUID loteId, UsuarioAutenticado ator) {
        // em transacao: e ela que leva o tenant ao banco (sem isso o RLS esconde o lote)
        tx.executeWithoutResult(s -> conferirLoteNaTransacao(loteId, ator));
    }

    private void conferirLoteNaTransacao(UUID loteId, UsuarioAutenticado ator) {
        Map<String, Object> l = jdbc.queryForList("SELECT estado, autor_usuario_id FROM assinatura_lote WHERE id = ?", loteId)
                .stream().findFirst().orElseThrow(() -> new RecursoNaoEncontradoException("Lote de assinatura", loteId));
        if (!ator.temPapel(UsuarioAutenticado.MASTER) && !ator.id().equals(l.get("autor_usuario_id"))) {
            throw new AccessDeniedException("O lote foi montado por outra pessoa");
        }
        if (!AGUARDANDO.equals(l.get("estado"))) {
            throw RegraNegocioException.of("LOTE_NAO_AGUARDA_AUTORIZACAO",
                    "O lote esta em " + l.get("estado") + "; so lotes AGUARDANDO_AUTORIZACAO seguem para o Gov.br");
        }
    }

    private String subdominioAtual() {
        return tenants.subdominioDe(TenantContext.require()).orElseThrow(() -> new IllegalStateException("municipio sem subdominio"));
    }

    private void exigirConfigurado() {
        if (!propriedades.assinaturaConfigurada()) throw new GovBrNaoConfiguradoException(propriedades.motivoAssinaturaNaoConfigurada());
    }

    private record Pendente(UUID processoId, String hash, int versao) {}
}
