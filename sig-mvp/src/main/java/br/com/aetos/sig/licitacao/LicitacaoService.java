package br.com.aetos.sig.licitacao;

import br.com.aetos.sig.auditoria.AuditoriaService;
import br.com.aetos.sig.licitacao.LicitacaoAnalise.Media;
import br.com.aetos.sig.licitacao.LicitacaoAnalise.Passagem;
import br.com.aetos.sig.secretaria.Escopo;
import br.com.aetos.sig.secretaria.EscopoSecretaria;
import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import br.com.aetos.sig.shared.error.RegraNegocioException;
import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import br.com.aetos.sig.shared.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Ciclo de Compras (Lei 14.133): lista as licitacoes com a etapa em que cada uma esta, o tempo medio por etapa (do
 * proprio historico do municipio) e os gargalos. Tudo por JDBC com {@code tenant_id} explicito, alem do RLS do banco.
 * Usuario de secretaria so enxerga e cria compras da propria secretaria (falha fechada, como no resto do SIG).
 * Cada criacao e cada avanco entram na trilha de auditoria.
 */
@Service
@RequiredArgsConstructor
public class LicitacaoService {

    static final int LIMITE_ITENS = 200;
    private static final Set<String> MODALIDADES = Set.of("PREGAO", "CONCORRENCIA", "CONCURSO", "LEILAO",
            "DIALOGO_COMPETITIVO", "DISPENSA", "INEXIGIBILIDADE");

    private final JdbcTemplate jdbc;
    private final EscopoSecretaria escopo;
    private final AuditoriaService auditoria;
    private final Clock clock;

    private record Linha(UUID id, String numero, String objeto, String modalidade, EtapaLicitacao etapa, String situacao,
                         BigDecimal valorEstimado, BigDecimal valorHomologado, UUID secretariaId, String secretariaNome,
                         UUID processoId, UUID contratoId, Instant entrouNaEtapa, Instant abertaEm) {}

    // ------------------------------------------------------------------ leitura

    @Transactional(readOnly = true)
    public LicitacaoDto.Painel painel() {
        Escopo e = escopo.atual();
        UUID tenant = TenantContext.require();
        Instant agora = clock.instant();

        // historico do municipio inteiro (agregado, nada nominal): base das medias
        List<Passagem> historico = jdbc.query(
                "SELECT etapa, entrou_em, saiu_em FROM licitacao_etapa WHERE tenant_id = ? AND saiu_em IS NOT NULL",
                (rs, i) -> new Passagem(EtapaLicitacao.valueOf(rs.getString("etapa")),
                        rs.getTimestamp("entrou_em").toInstant(), rs.getTimestamp("saiu_em").toInstant()), tenant);
        Map<EtapaLicitacao, Media> medias = LicitacaoAnalise.mediaPorEtapa(historico);

        List<Linha> linhas = e.semAcesso() ? List.of() : carregar(tenant, e);
        List<LicitacaoDto.Item> itens = new ArrayList<>();
        Map<EtapaLicitacao, Integer> andamento = new EnumMap<>(EtapaLicitacao.class);
        Map<EtapaLicitacao, List<Long>> travadas = new EnumMap<>(EtapaLicitacao.class);
        BigDecimal valorEmAndamento = BigDecimal.ZERO;
        int concluidas = 0;
        int totalTravadas = 0;

        for (Linha l : linhas) {
            boolean ativa = "EM_ANDAMENTO".equals(l.situacao());
            LicitacaoAnalise.Situacao s = null;
            if (ativa && l.entrouNaEtapa() != null) {
                s = LicitacaoAnalise.avaliar(l.etapa(), l.entrouNaEtapa(), agora, medias.get(l.etapa()));
                andamento.merge(l.etapa(), 1, Integer::sum);
                valorEmAndamento = valorEmAndamento.add(l.valorEstimado());
                travadas.computeIfAbsent(l.etapa(), k -> new ArrayList<>());
                if (s.travada()) {
                    travadas.get(l.etapa()).add(s.diasNaEtapa());
                    totalTravadas++;
                }
            }
            if ("CONCLUIDA".equals(l.situacao())) concluidas++;
            if (itens.size() < LIMITE_ITENS) {
                itens.add(new LicitacaoDto.Item(l.id(), l.numero(), l.objeto(), l.modalidade(), l.etapa().name(),
                        l.etapa().rotulo(), l.situacao(), l.valorEstimado(), l.valorHomologado(), l.secretariaId(),
                        l.secretariaNome(), l.processoId(), l.contratoId(), l.abertaEm(),
                        s == null ? null : s.diasNaEtapa(), s != null && s.travada(), s == null ? null : s.mensagem()));
            }
        }

        List<LicitacaoDto.Etapa> etapas = new ArrayList<>();
        for (EtapaLicitacao et : EtapaLicitacao.values()) {
            Media m = medias.get(et);
            etapas.add(new LicitacaoDto.Etapa(et.name(), et.rotulo(), et.descricao(), andamento.getOrDefault(et, 0),
                    travadas.getOrDefault(et, List.of()).size(), m == null ? null : m.dias(), m == null ? 0 : m.amostras(),
                    LicitacaoAnalise.limiteDias(et, m)));
        }
        List<String> gargalos = LicitacaoAnalise.gargalos(travadas).stream().map(LicitacaoAnalise.Gargalo::mensagem).toList();

        // ordem do painel: travadas primeiro, depois as que estao ha mais tempo na etapa; concluidas por ultimo
        itens.sort(java.util.Comparator
                .comparing((LicitacaoDto.Item i) -> !"EM_ANDAMENTO".equals(i.situacao()))
                .thenComparing(i -> !i.travada())
                .thenComparing(i -> i.diasNaEtapa() == null ? 0 : -i.diasNaEtapa()));

        return new LicitacaoDto.Painel(LocalDate.now(clock),
                new LicitacaoDto.Resumo(andamento.values().stream().mapToInt(Integer::intValue).sum(), concluidas, totalTravadas,
                        valorEmAndamento, cicloMedio(tenant)),
                etapas, gargalos, itens, linhas.size() > LIMITE_ITENS);
    }

    private List<Linha> carregar(UUID tenant, Escopo e) {
        String filtro = e.restrito() ? " AND l.secretaria_id = ?" : "";
        Object[] args = e.restrito() ? new Object[] {tenant, e.secretariaId()} : new Object[] {tenant};
        return jdbc.query("""
                SELECT l.id, l.numero, l.objeto, l.modalidade, l.etapa_atual, l.situacao, l.valor_estimado, l.valor_homologado,
                       l.secretaria_id, s.nome AS secretaria_nome, l.processo_id, l.contrato_id, l.created_at,
                       (SELECT g.entrou_em FROM licitacao_etapa g WHERE g.tenant_id = l.tenant_id AND g.licitacao_id = l.id
                           AND g.saiu_em IS NULL) AS entrou_na_etapa
                  FROM licitacao l
                  LEFT JOIN secretaria s ON s.tenant_id = l.tenant_id AND s.id = l.secretaria_id
                 WHERE l.tenant_id = ?""" + filtro + " ORDER BY l.created_at DESC, l.id",
                (rs, i) -> new Linha(rs.getObject("id", UUID.class), rs.getString("numero"), rs.getString("objeto"),
                        rs.getString("modalidade"), EtapaLicitacao.valueOf(rs.getString("etapa_atual")), rs.getString("situacao"),
                        rs.getBigDecimal("valor_estimado"), rs.getBigDecimal("valor_homologado"),
                        rs.getObject("secretaria_id", UUID.class), rs.getString("secretaria_nome"),
                        rs.getObject("processo_id", UUID.class), rs.getObject("contrato_id", UUID.class),
                        rs.getTimestamp("entrou_na_etapa") == null ? null : rs.getTimestamp("entrou_na_etapa").toInstant(),
                        rs.getTimestamp("created_at").toInstant()),
                args);
    }

    /** Dias medios entre a primeira entrada e a ultima saida das compras concluidas; nulo sem nenhuma. */
    private BigDecimal cicloMedio(UUID tenant) {
        Double dias = jdbc.queryForObject("""
                SELECT avg(extract(epoch FROM (x.fim - x.inicio)) / 86400.0)
                  FROM (SELECT min(g.entrou_em) AS inicio, max(g.saiu_em) AS fim
                          FROM licitacao l JOIN licitacao_etapa g ON g.tenant_id = l.tenant_id AND g.licitacao_id = l.id
                         WHERE l.tenant_id = ? AND l.situacao = 'CONCLUIDA'
                         GROUP BY l.id) x""", Double.class, tenant);
        return dias == null ? null : BigDecimal.valueOf(dias).setScale(1, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ escrita

    @Transactional
    public LicitacaoDto.Item criar(LicitacaoDto.Criar c) {
        Escopo e = escopo.atual();
        if (e.semAcesso()) {
            throw new AccessDeniedException("Seu usuário não tem secretaria atribuída; peça ao administrador para vinculá-la");
        }
        if (!MODALIDADES.contains(c.modalidade())) {
            throw RegraNegocioException.of("MODALIDADE_INVALIDA", "Modalidade inválida: " + c.modalidade());
        }
        UUID secretaria = e.restrito() ? e.secretariaId() : c.secretariaId();
        if (e.restrito() && c.secretariaId() != null && !c.secretariaId().equals(e.secretariaId())) {
            throw new AccessDeniedException("Você só pode abrir compras da sua própria secretaria");
        }
        UUID tenant = TenantContext.require();
        if (secretaria != null) {
            exigir(tenant, "secretaria", secretaria, "Secretaria");
        }
        if (c.processoId() != null) {
            exigir(tenant, "processo", c.processoId(), "Processo");
        }
        Integer repetido = jdbc.queryForObject("SELECT count(*) FROM licitacao WHERE tenant_id = ? AND numero = ?",
                Integer.class, tenant, c.numero().trim());
        if (repetido != null && repetido > 0) {
            throw RegraNegocioException.of("LICITACAO_DUPLICADA", "Já existe uma licitação com o número " + c.numero().trim());
        }

        UsuarioAutenticado u = usuarioAtual();
        String autor = u == null ? "sistema" : u.username();
        UUID id = jdbc.queryForObject("""
                INSERT INTO licitacao (tenant_id, numero, objeto, modalidade, valor_estimado, secretaria_id, processo_id,
                                       created_by, updated_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id""", UUID.class,
                tenant, c.numero().trim(), c.objeto().trim(), c.modalidade(), c.valorEstimado(), secretaria, c.processoId(), autor, autor);
        jdbc.update("INSERT INTO licitacao_etapa (tenant_id, licitacao_id, etapa, entrou_em, responsavel) VALUES (?, ?, 'DFD', ?, ?)",
                tenant, id, Timestamp.from(clock.instant()), autor);
        auditoria.registrar("LICITACAO_CRIADA", "LICITACAO", id, c.numero().trim() + " · " + c.modalidade() + " · " + c.objeto().trim());
        return painel().itens().stream().filter(i -> i.id().equals(id)).findFirst()
                .orElseThrow(() -> new RecursoNaoEncontradoException("Licitação", id));
    }

    /**
     * Fecha a etapa atual e abre a proxima; na homologacao, conclui a compra (e registra o valor homologado e o
     * contrato gerado, se informados). O registro e FOR UPDATE: dois avancos simultaneos se enfileiram.
     */
    @Transactional
    public LicitacaoDto.Item avancar(UUID id, LicitacaoDto.Avancar corpo) {
        Escopo e = escopo.atual();
        UUID tenant = TenantContext.require();
        var atual = jdbc.query("SELECT etapa_atual, situacao, secretaria_id, numero FROM licitacao WHERE tenant_id = ? AND id = ? FOR UPDATE",
                (rs, i) -> new String[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)}, tenant, id)
                .stream().findFirst().orElseThrow(() -> new RecursoNaoEncontradoException("Licitação", id));
        UUID secretaria = atual[2] == null ? null : UUID.fromString(atual[2]);
        if (e.semAcesso() || !e.permite(secretaria)) {
            throw new RecursoNaoEncontradoException("Licitação", id);   // de outra secretaria: nao existe para este usuario
        }
        if (!"EM_ANDAMENTO".equals(atual[1])) {
            throw RegraNegocioException.of("LICITACAO_ENCERRADA", "A licitação " + atual[3] + " já está " + atual[1] + " e não avança");
        }
        EtapaLicitacao etapa = EtapaLicitacao.valueOf(atual[0]);
        EtapaLicitacao proxima = etapa.proxima();
        if (proxima != null && corpo != null && (corpo.contratoId() != null || corpo.valorHomologado() != null)) {
            throw RegraNegocioException.of("DADO_DE_CONCLUSAO_FORA_DE_HORA",
                    "Valor homologado e contrato só podem ser informados ao concluir a homologação");
        }

        UsuarioAutenticado u = usuarioAtual();
        String autor = u == null ? "sistema" : u.username();
        Timestamp agora = Timestamp.from(clock.instant());
        jdbc.update("UPDATE licitacao_etapa SET saiu_em = ? WHERE tenant_id = ? AND licitacao_id = ? AND saiu_em IS NULL",
                agora, tenant, id);
        if (proxima != null) {
            jdbc.update("UPDATE licitacao SET etapa_atual = ?, updated_by = ? WHERE tenant_id = ? AND id = ?",
                    proxima.name(), autor, tenant, id);
            jdbc.update("INSERT INTO licitacao_etapa (tenant_id, licitacao_id, etapa, entrou_em, responsavel) VALUES (?, ?, ?, ?, ?)",
                    tenant, id, proxima.name(), agora, autor);
            auditoria.registrar("LICITACAO_AVANCOU", "LICITACAO", id, atual[3] + ": " + etapa.rotulo() + " para " + proxima.rotulo());
        } else {
            UUID contrato = corpo == null ? null : corpo.contratoId();
            if (contrato != null) {
                exigir(tenant, "contrato", contrato, "Contrato");
            }
            jdbc.update("UPDATE licitacao SET situacao = 'CONCLUIDA', valor_homologado = ?, contrato_id = ?, updated_by = ? "
                    + "WHERE tenant_id = ? AND id = ?", corpo == null ? null : corpo.valorHomologado(), contrato, autor, tenant, id);
            auditoria.registrar("LICITACAO_CONCLUIDA", "LICITACAO", id, atual[3] + " homologada"
                    + (contrato == null ? "" : " · contrato " + contrato));
        }
        return painel().itens().stream().filter(i -> i.id().equals(id)).findFirst()
                .orElseThrow(() -> new RecursoNaoEncontradoException("Licitação", id));
    }

    /** O registro referenciado precisa existir NO MUNICIPIO (404, nunca revela que existe em outro). */
    private void exigir(UUID tenant, String tabela, UUID id, String rotulo) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM " + tabela + " WHERE tenant_id = ? AND id = ?", Integer.class, tenant, id);
        if (n == null || n == 0) {
            throw new RecursoNaoEncontradoException(rotulo, id);
        }
    }

    private static UsuarioAutenticado usuarioAtual() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth instanceof JwtAuthenticationToken jwt ? UsuarioAutenticado.from(jwt.getToken()) : null;
    }
}
