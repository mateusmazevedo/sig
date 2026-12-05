package br.com.aetos.sig.fiscal;

import br.com.aetos.sig.executivo.LrfService;
import br.com.aetos.sig.fiscal.FiscalDto.Arrecadacao;
import br.com.aetos.sig.fiscal.FiscalDto.ExecucaoOrcamentaria;
import br.com.aetos.sig.fiscal.FiscalDto.Folha;
import br.com.aetos.sig.fiscal.FiscalDto.Pessoal;
import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import br.com.aetos.sig.secretaria.Escopo;
import br.com.aetos.sig.secretaria.EscopoSecretaria;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

/**
 * Leitura dos modulos fiscais. Sem a competencia, devolve a mais recente carregada para o municipio; sem dados,
 * 404 (a tela mostra o estado vazio). O municipio nunca e parametro: o Hibernate (@TenantId) filtra as consultas e o
 * RLS do banco barra o resto.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FiscalService {

    private static final BigDecimal CEM = BigDecimal.valueOf(100);

    private final ReceitaFonteRepository receitas;
    private final DividaAtivaRepository dividas;
    private final CaixaSaldoRepository caixa;
    private final CaixaObrigacaoRepository obrigacoes;
    private final ExecucaoSecretariaRepository execucoes;
    private final MinimoConstitucionalRepository minimos;
    private final FolhaSecretariaRepository folhaSecretarias;
    private final FolhaVinculoRepository folhaVinculos;
    private final LrfService lrf;
    private final EscopoSecretaria escopo;

    public Arrecadacao arrecadacao(YearMonth pedida) {
        LocalDate comp = competencia(pedida, receitas.findFirstByOrderByCompetenciaDesc().map(ReceitaFonte::getCompetencia));
        List<FiscalDto.Receita> linhas = receitas.findByCompetenciaOrderByFonteAsc(comp).stream()
                .map(r -> new FiscalDto.Receita(r.getFonte(), r.getPrevisaoAnual(), r.getMetaMes(), r.getArrecadadoMes(),
                        r.getAcumulado(), r.getAcumuladoAnoAnterior(), informado(r.getLancadoMes()),
                        DividaAtivaCalculo.inadimplencia(r.getLancadoMes(), r.getArrecadadoMes())))
                .toList();
        semDados(linhas.isEmpty(), comp);
        List<FiscalDto.Caixa> saldos = caixa.findByCompetenciaOrderByOrigemAsc(comp).stream()
                .map(c -> new FiscalDto.Caixa(c.getOrigem(), c.isVinculado(), c.getSaldo()))
                .toList();
        BigDecimal aPagar = obrigacoes.findByCompetencia(comp).map(CaixaObrigacao::getObrigacoesAPagar)
                .orElse(BigDecimal.ZERO);
        return new Arrecadacao(comp, linhas, saldos, aPagar, lancadoVsArrecadado(linhas));
    }

    /** Divida ativa agregada da competencia (mais recente carregada, se nao informada). 404 sem dados. */
    public FiscalDto.DividaAtiva dividaAtiva(YearMonth pedida) {
        LocalDate comp = competencia(pedida, dividas.findFirstByOrderByCompetenciaDesc().map(DividaAtiva::getCompetencia));
        List<DividaAtiva> linhas = dividas.findByCompetencia(comp);
        if (linhas.isEmpty()) {
            throw new RecursoNaoEncontradoException("Nao ha divida ativa carregada para a competencia " + YearMonth.from(comp));
        }
        return DividaAtivaCalculo.agregar(comp, linhas);
    }

    /** So as fontes com lancamento informado entram: comparar lancado de umas com arrecadado de todas distorceria. */
    private static FiscalDto.LancadoVsArrecadado lancadoVsArrecadado(List<FiscalDto.Receita> linhas) {
        List<FiscalDto.Receita> com = linhas.stream().filter(r -> r.lancadoMes() != null).toList();
        if (com.isEmpty()) {
            return null;
        }
        BigDecimal lancado = com.stream().map(FiscalDto.Receita::lancadoMes).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal arrecadado = com.stream().map(FiscalDto.Receita::arrecadadoMes).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new FiscalDto.LancadoVsArrecadado(lancado, arrecadado, lancado.subtract(arrecadado).max(BigDecimal.ZERO),
                DividaAtivaCalculo.inadimplencia(lancado, arrecadado));
    }

    private static BigDecimal informado(BigDecimal lancado) {
        return lancado == null || lancado.signum() <= 0 ? null : lancado;
    }

    /** Execucao por secretaria. Usuario de secretaria ve so a propria e nao ve os minimos (sao do municipio). */
    public ExecucaoOrcamentaria execucao(YearMonth pedida) {
        Escopo e = escopo.atual();
        Optional<LocalDate> recente = e.restrito()
                ? e.secretariaId() == null ? Optional.empty()
                    : execucoes.findFirstBySecretariaIdOrderByCompetenciaDesc(e.secretariaId()).map(ExecucaoSecretaria::getCompetencia)
                : execucoes.findFirstByOrderByCompetenciaDesc().map(ExecucaoSecretaria::getCompetencia);
        LocalDate comp = competencia(pedida, recente);
        List<FiscalDto.Execucao> linhas = execucoes.findByCompetencia(comp).stream()
                .filter(x -> e.permite(x.getSecretariaId()))
                .sorted(java.util.Comparator.comparing(x -> x.getSecretaria().getNome(), String.CASE_INSENSITIVE_ORDER))
                .map(x -> new FiscalDto.Execucao(x.getSecretariaId(), x.getSecretaria().getNome(), x.getDotacaoAtualizada(),
                        x.getEmpenhado(), x.getLiquidado(), x.getPago()))
                .toList();
        semDados(linhas.isEmpty(), comp);
        List<FiscalDto.Minimo> pisos = e.restrito() ? List.of() : minimos.findByCompetenciaOrderByAreaAsc(comp).stream()
                .map(m -> new FiscalDto.Minimo(m.getArea(), m.getFundamento(), m.getMinimoPct(), m.getAplicadoPct()))
                .toList();
        return new ExecucaoOrcamentaria(comp, linhas, pisos);
    }

    /**
     * Folha por secretaria. Usuario de secretaria ve so a propria; o corte por vinculo e o percentual de pessoal
     * sobre a RCL sao do municipio inteiro e nao aparecem para ele.
     */
    public Folha folha(YearMonth pedida) {
        Escopo e = escopo.atual();
        Optional<LocalDate> recente = e.restrito()
                ? e.secretariaId() == null ? Optional.empty()
                    : folhaSecretarias.findFirstBySecretariaIdOrderByCompetenciaDesc(e.secretariaId()).map(FolhaSecretaria::getCompetencia)
                : folhaSecretarias.findFirstByOrderByCompetenciaDesc().map(FolhaSecretaria::getCompetencia);
        LocalDate comp = competencia(pedida, recente);
        List<FiscalDto.FolhaUnidade> unidades = folhaSecretarias.findByCompetencia(comp).stream()
                .filter(f -> e.permite(f.getSecretariaId()))
                .sorted(java.util.Comparator.comparing(f -> f.getSecretaria().getNome(), String.CASE_INSENSITIVE_ORDER))
                .map(f -> new FiscalDto.FolhaUnidade(f.getSecretariaId(), f.getSecretaria().getNome(), f.getServidores(), f.getBruto(),
                        f.getEncargos(), f.getLiquido(), f.getBrutoMesAnterior()))
                .toList();
        semDados(unidades.isEmpty(), comp);
        List<FiscalDto.FolhaVinculo> porVinculo = e.restrito() ? List.of() : folhaVinculos.findByCompetenciaOrderByVinculoAsc(comp).stream()
                .map(v -> new FiscalDto.FolhaVinculo(v.getVinculo(), v.getServidores(), v.getBruto()))
                .toList();
        return new Folha(comp, unidades, porVinculo, e.restrito() ? null : pessoal());
    }

    /** Reaproveita a apuracao da LRF do painel: uma unica fonte de verdade para o percentual de pessoal. */
    private Pessoal pessoal() {
        return lrf.resumoSeHouver()
                .map(r -> new Pessoal(r.competencia(), r.percentualPessoal(), r.limitePct(),
                        r.limitePct().multiply(r.alertaPct()).divide(CEM, 2, RoundingMode.HALF_UP),
                        r.limitePct().multiply(r.prudencialPct()).divide(CEM, 2, RoundingMode.HALF_UP)))
                .orElse(null);
    }

    private static LocalDate competencia(YearMonth pedida, Optional<LocalDate> maisRecente) {
        if (pedida != null) {
            return pedida.atDay(1);
        }
        return maisRecente.orElseThrow(() -> new RecursoNaoEncontradoException(
                "Ainda nao ha dados fiscais carregados para este municipio"));
    }

    private static void semDados(boolean vazio, LocalDate comp) {
        if (vazio) {
            throw new RecursoNaoEncontradoException("Nao ha dados fiscais para a competencia " + YearMonth.from(comp));
        }
    }
}
