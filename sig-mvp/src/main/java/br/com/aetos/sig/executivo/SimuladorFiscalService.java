package br.com.aetos.sig.executivo;

import br.com.aetos.sig.executivo.SimuladorCalculo.Base;
import br.com.aetos.sig.executivo.SimuladorCalculo.MinimoBase;
import br.com.aetos.sig.executivo.SimuladorDto.Premissas;
import br.com.aetos.sig.executivo.SimuladorDto.Resultado;
import br.com.aetos.sig.fiscal.CaixaObrigacao;
import br.com.aetos.sig.fiscal.CaixaObrigacaoRepository;
import br.com.aetos.sig.fiscal.CaixaSaldo;
import br.com.aetos.sig.fiscal.CaixaSaldoRepository;
import br.com.aetos.sig.fiscal.FolhaSecretaria;
import br.com.aetos.sig.fiscal.FolhaSecretariaRepository;
import br.com.aetos.sig.fiscal.MinimoConstitucional;
import br.com.aetos.sig.fiscal.MinimoConstitucionalRepository;
import br.com.aetos.sig.fiscal.ReceitaFonte;
import br.com.aetos.sig.fiscal.ReceitaFonteRepository;
import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import br.com.aetos.sig.shared.tenant.TenantContext;
import br.com.aetos.sig.shared.tenant.TenantParametros;
import br.com.aetos.sig.shared.tenant.TenantParametrosRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Simulador de cenarios orcamentarios (Inovacao 3.3). {@link #simular} so LE: roda em transacao somente-leitura (o
 * banco recusaria qualquer escrita) e recalcula tudo em memoria sobre os numeros reais do municipio. So
 * {@link #salvar} escreve, e unicamente em simulacao_cenario (as premissas e o resumo do resultado).
 */
@Service
@RequiredArgsConstructor
public class SimuladorFiscalService {

    static final int CENARIOS_LISTADOS = 20;

    private final LrfApuracaoRepository apuracoes;
    private final TenantParametrosRepository parametros;
    private final FolhaSecretariaRepository folha;
    private final ReceitaFonteRepository receitas;
    private final CaixaSaldoRepository caixa;
    private final CaixaObrigacaoRepository obrigacoes;
    private final MinimoConstitucionalRepository minimos;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    @Transactional(readOnly = true)
    public Resultado simular(Premissas premissas) {
        Base base = base();
        var pessoal = SimuladorCalculo.pessoal(base, premissas);
        var mins = SimuladorCalculo.minimos(base, premissas);
        var cx = SimuladorCalculo.caixa(base, premissas, pessoal);
        var veredito = SimuladorCalculo.veredito(pessoal, mins, cx);
        return new Resultado(true, clock.instant(), premissas, base.competenciaLrf(), pessoal, mins,
                base.baseAnualReceita() != null && !mins.isEmpty(), cx, veredito,
                SimuladorCalculo.alertas(pessoal, mins, cx), pressupostos(base));
    }

    // ------------------------------------------------------------------ cenarios salvos

    /** Recalcula no servidor (nunca confia num resultado vindo do cliente) e guarda premissas + resumo. */
    @Transactional
    public SimuladorDto.CenarioSalvo salvar(String nome, Premissas premissas) {
        Resultado r = simular(premissas);
        UsuarioAutenticado u = usuarioAtual();
        try {
            ObjectNode resumo = json.createObjectNode();
            resumo.put("percentualBase", r.pessoal().percentualBase());
            resumo.put("percentualCenario", r.pessoal().percentualCenario());
            resumo.put("nivelCenario", r.pessoal().nivelCenario().name());
            resumo.put("veredito", r.veredito().name());
            resumo.set("alertas", json.valueToTree(r.alertas()));
            UUID id = jdbc.queryForObject("""
                    INSERT INTO simulacao_cenario (tenant_id, nome, premissas, resultado, criado_por)
                    VALUES (?, ?, ?::jsonb, ?::jsonb, ?) RETURNING id""", UUID.class,
                    TenantContext.require(), nome.trim(), json.writeValueAsString(premissas), json.writeValueAsString(resumo),
                    u == null ? null : u.username());
            return listar().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    @Transactional(readOnly = true)
    public List<SimuladorDto.CenarioSalvo> listar() {
        return jdbc.query("""
                SELECT id, nome, premissas, resultado, criado_por, criado_em FROM simulacao_cenario
                 WHERE tenant_id = ? ORDER BY criado_em DESC, id LIMIT ?""",
                (rs, i) -> {
                    try {
                        return new SimuladorDto.CenarioSalvo(rs.getObject("id", UUID.class), rs.getString("nome"),
                                rs.getTimestamp("criado_em").toInstant(), rs.getString("criado_por"),
                                json.readValue(rs.getString("premissas"), Premissas.class), json.readTree(rs.getString("resultado")));
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException(e);
                    }
                }, TenantContext.require(), CENARIOS_LISTADOS);
    }

    // ------------------------------------------------------------------ base real

    private Base base() {
        List<LrfApuracaoMensal> recentes = apuracoes.findTop12ByOrderByCompetenciaDesc();
        if (recentes.isEmpty()) {
            throw new RecursoNaoEncontradoException("Ainda nao ha apuracao da LRF para simular");
        }
        LrfApuracaoMensal lrf = recentes.get(0);
        TenantParametros p = parametros.buscar(TenantContext.require());

        BigDecimal encargosPct = null;
        var ultimaFolha = folha.findFirstByOrderByCompetenciaDesc();
        if (ultimaFolha.isPresent()) {
            List<FolhaSecretaria> linhas = folha.findByCompetencia(ultimaFolha.get().getCompetencia());
            BigDecimal bruto = linhas.stream().map(FolhaSecretaria::getBruto).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal enc = linhas.stream().map(FolhaSecretaria::getEncargos).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (bruto.signum() > 0) {
                encargosPct = enc.multiply(BigDecimal.valueOf(100)).divide(bruto, 2, RoundingMode.HALF_UP);
            }
        }

        BigDecimal receitaMensal = null;
        BigDecimal baseAnual = null;
        var ultimaReceita = receitas.findFirstByOrderByCompetenciaDesc();
        if (ultimaReceita.isPresent()) {
            List<ReceitaFonte> fontes = receitas.findByCompetenciaOrderByFonteAsc(ultimaReceita.get().getCompetencia());
            receitaMensal = fontes.stream().map(ReceitaFonte::getArrecadadoMes).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal soma = fontes.stream().map(ReceitaFonte::getPrevisaoAnual).reduce(BigDecimal.ZERO, BigDecimal::add);
            baseAnual = soma.signum() > 0 ? soma : null;
        }

        BigDecimal caixaLivre = null;
        BigDecimal aPagar = null;
        var ultimoCaixa = caixa.findFirstByOrderByCompetenciaDesc();
        if (ultimoCaixa.isPresent()) {
            LocalDate comp = ultimoCaixa.get().getCompetencia();
            caixaLivre = caixa.findByCompetenciaOrderByOrigemAsc(comp).stream().filter(c -> !c.isVinculado())
                    .map(CaixaSaldo::getSaldo).reduce(BigDecimal.ZERO, BigDecimal::add);
            aPagar = obrigacoes.findByCompetencia(comp).map(CaixaObrigacao::getObrigacoesAPagar).orElse(BigDecimal.ZERO);
        }

        List<MinimoBase> pisos = new ArrayList<>();
        LocalDate compMinimos = null;
        var ultimoMinimo = minimos.findFirstByOrderByCompetenciaDesc();
        if (ultimoMinimo.isPresent()) {
            compMinimos = ultimoMinimo.get().getCompetencia();
            for (MinimoConstitucional m : minimos.findByCompetenciaOrderByAreaAsc(compMinimos)) {
                pisos.add(new MinimoBase(m.getArea(), m.getFundamento(), m.getMinimoPct(), m.getAplicadoPct()));
            }
        }
        return new Base(lrf.getCompetencia(), lrf.getRcl12m(), lrf.getDespesaPessoal12m(), p.limiteLrfPessoalPct(),
                p.lrfAlertaPct(), p.lrfPrudencialPct(), encargosPct, receitaMensal, caixaLivre, aPagar, pisos, compMinimos, baseAnual);
    }

    private static List<String> pressupostos(Base b) {
        List<String> l = new ArrayList<>();
        l.add("Simulação em memória: nenhum dado real do município é alterado.");
        l.add("A despesa de pessoal e a RCL partem da apuração da LRF de " + String.format("%02d/%d", b.competenciaLrf().getMonthValue(), b.competenciaLrf().getYear())
                + " (janela de 12 meses). A queda de arrecadação reduz a RCL na mesma proporção.");
        l.add("Reajuste e contratações pesam nos meses informados em “meses de efeito”; novos servidores custam salário × (1 + encargos de "
                + (b.encargosPct() == null ? SimuladorCalculo.ENCARGOS_PADRAO_PCT + "%, padrão" : b.encargosPct() + "%, da folha carregada") + ").");
        l.add("Mínimos constitucionais: o valor aplicado em ensino e saúde não muda; a base de receita encolhe com a queda, então o percentual sobe. Valores em R$ usam a soma das previsões anuais como base (estimativa).");
        l.add("Caixa: disponibilidade líquida atual (caixa livre menos obrigações) menos, a cada mês, a receita perdida e o custo adicional de pessoal.");
        return l;
    }

    private static UsuarioAutenticado usuarioAtual() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth instanceof JwtAuthenticationToken jwt ? UsuarioAutenticado.from(jwt.getToken()) : null;
    }
}
