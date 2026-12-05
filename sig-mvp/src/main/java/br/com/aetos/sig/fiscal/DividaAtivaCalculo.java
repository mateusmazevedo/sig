package br.com.aetos.sig.fiscal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Agregacao pura da divida ativa (sem banco): totais, taxa de recuperacao, fatias por tributo, faixa e bairro e a
 * concentracao. Separada do service para ser testada so com numeros.
 */
final class DividaAtivaCalculo {

    /** Ordem de gravidade crescente das faixas (e a ordem de exibicao). */
    static final List<String> FAIXAS = List.of("ATE_90_DIAS", "91_A_180_DIAS", "181_A_365_DIAS", "ACIMA_365_DIAS");
    static final int BAIRROS_EXIBIDOS = 8;
    static final String DEMAIS = "Demais bairros";
    private static final BigDecimal CEM = BigDecimal.valueOf(100);

    private DividaAtivaCalculo() {}

    static FiscalDto.DividaAtiva agregar(LocalDate competencia, List<DividaAtiva> linhas) {
        BigDecimal saldo = somar(linhas, DividaAtiva::getSaldoAberto);
        BigDecimal recuperado = somar(linhas, DividaAtiva::getRecuperado);
        int inscricoes = linhas.stream().mapToInt(DividaAtiva::getQtdInscricoes).sum();

        List<FiscalDto.DividaFatia> porTributo = fatias(linhas, DividaAtiva::getTributo, saldo, null);
        List<FiscalDto.DividaFatia> porFaixa = fatias(linhas, DividaAtiva::getFaixaAtraso, saldo, FAIXAS);
        List<FiscalDto.DividaFatia> todosBairros = fatias(linhas, DividaAtiva::getBairro, saldo, null);

        BigDecimal top3 = todosBairros.stream().limit(3).map(FiscalDto.DividaFatia::participacaoPct)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(1, RoundingMode.HALF_UP);
        BigDecimal acima365 = porFaixa.stream().filter(f -> "ACIMA_365_DIAS".equals(f.chave()))
                .map(FiscalDto.DividaFatia::participacaoPct).findFirst().orElse(BigDecimal.ZERO);

        List<FiscalDto.DividaCelula> matriz = new ArrayList<>();
        Map<String, BigDecimal> celulas = new LinkedHashMap<>();
        for (DividaAtiva l : linhas) {
            celulas.merge(l.getTributo() + "|" + l.getFaixaAtraso(), l.getSaldoAberto(), BigDecimal::add);
        }
        celulas.forEach((k, v) -> {
            String[] p = k.split("\\|");
            matriz.add(new FiscalDto.DividaCelula(p[0], p[1], v));
        });
        matriz.sort(Comparator.comparing(FiscalDto.DividaCelula::tributo)
                .thenComparingInt(c -> FAIXAS.indexOf(c.faixa())));

        return new FiscalDto.DividaAtiva(competencia, inscricoes, saldo, recuperado,
                taxaRecuperacao(saldo, recuperado), top3, acima365, porTributo, porFaixa,
                comDemais(todosBairros), matriz);
    }

    /** recuperado / (saldo + recuperado), em %. Sem nada a receber nem recuperado: 0. */
    static BigDecimal taxaRecuperacao(BigDecimal saldo, BigDecimal recuperado) {
        BigDecimal base = saldo.add(recuperado);
        return base.signum() == 0 ? BigDecimal.ZERO.setScale(1)
                : recuperado.multiply(CEM).divide(base, 1, RoundingMode.HALF_UP);
    }

    /** Inadimplencia do lancamento: (lancado - arrecadado) / lancado, em %. Sem lancamento: nula; nunca negativa. */
    static BigDecimal inadimplencia(BigDecimal lancado, BigDecimal arrecadado) {
        if (lancado == null || lancado.signum() <= 0) {
            return null;
        }
        BigDecimal falta = lancado.subtract(arrecadado).max(BigDecimal.ZERO);
        return falta.multiply(CEM).divide(lancado, 1, RoundingMode.HALF_UP);
    }

    private static List<FiscalDto.DividaFatia> fatias(List<DividaAtiva> linhas, Function<DividaAtiva, String> chave,
                                                      BigDecimal total, List<String> ordemFixa) {
        Map<String, List<DividaAtiva>> grupos = new LinkedHashMap<>();
        linhas.forEach(l -> grupos.computeIfAbsent(chave.apply(l), k -> new ArrayList<>()).add(l));
        List<FiscalDto.DividaFatia> out = new ArrayList<>();
        grupos.forEach((k, ls) -> {
            BigDecimal s = somar(ls, DividaAtiva::getSaldoAberto);
            BigDecimal r = somar(ls, DividaAtiva::getRecuperado);
            out.add(new FiscalDto.DividaFatia(k, ls.stream().mapToInt(DividaAtiva::getQtdInscricoes).sum(), s, r,
                    total.signum() == 0 ? BigDecimal.ZERO.setScale(1)
                            : s.multiply(CEM).divide(total, 1, RoundingMode.HALF_UP),
                    taxaRecuperacao(s, r)));
        });
        if (ordemFixa != null) {
            out.sort(Comparator.comparingInt(f -> ordemFixa.indexOf(f.chave())));
        } else {
            out.sort(Comparator.comparing(FiscalDto.DividaFatia::saldoAberto).reversed()
                    .thenComparing(FiscalDto.DividaFatia::chave));
        }
        return out;
    }

    /** Os maiores bairros e o resto agrupado em "Demais bairros" (para o grafico nao virar uma lista infinita). */
    private static List<FiscalDto.DividaFatia> comDemais(List<FiscalDto.DividaFatia> bairros) {
        if (bairros.size() <= BAIRROS_EXIBIDOS) {
            return bairros;
        }
        List<FiscalDto.DividaFatia> top = new ArrayList<>(bairros.subList(0, BAIRROS_EXIBIDOS));
        List<FiscalDto.DividaFatia> resto = bairros.subList(BAIRROS_EXIBIDOS, bairros.size());
        BigDecimal saldo = resto.stream().map(FiscalDto.DividaFatia::saldoAberto).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal rec = resto.stream().map(FiscalDto.DividaFatia::recuperado).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal part = resto.stream().map(FiscalDto.DividaFatia::participacaoPct).reduce(BigDecimal.ZERO, BigDecimal::add);
        top.add(new FiscalDto.DividaFatia(DEMAIS, resto.stream().mapToInt(FiscalDto.DividaFatia::inscricoes).sum(),
                saldo, rec, part, taxaRecuperacao(saldo, rec)));
        return top;
    }

    private static BigDecimal somar(List<DividaAtiva> linhas, Function<DividaAtiva, BigDecimal> campo) {
        return linhas.stream().map(campo).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
