package br.com.aetos.sig.importacao;

import java.util.List;

/**
 * Modulos que aceitam carga por planilha, com as colunas que cada um le. O cabecalho da planilha e comparado sem
 * acento, sem maiusculas e com qualquer separador (so letras e numeros contam), entao "Dotação Atualizada",
 * "dotacao_atualizada" e "DOTACAO ATUALIZADA" sao a mesma coluna.
 */
public enum ModuloCarga {

    /** Uma linha por secretaria: servidores e valores da folha da competencia. */
    FOLHA(true, List.of(
            new Coluna("secretaria", true, "orgao", "unidade", "codigo", "codigo_secretaria", "nome_secretaria"),
            new Coluna("servidores", true, "qtd_servidores", "quantidade", "numero_servidores"),
            new Coluna("bruto", true, "folha_bruta", "total_bruto", "valor_bruto"),
            new Coluna("encargos", true, "encargos_patronais", "valor_encargos"),
            new Coluna("liquido", true, "folha_liquida", "total_liquido", "valor_liquido"),
            new Coluna("bruto_mes_anterior", false, "bruto_anterior", "mes_anterior", "folha_mes_anterior"))),

    /** Uma linha por secretaria: dotacao e os tres estagios da despesa. */
    EXECUCAO(true, List.of(
            new Coluna("secretaria", true, "orgao", "unidade", "codigo", "codigo_secretaria", "nome_secretaria"),
            new Coluna("dotacao_atualizada", true, "dotacao", "dotacao_autorizada", "orcamento_atualizado"),
            new Coluna("empenhado", true, "empenho", "valor_empenhado"),
            new Coluna("liquidado", true, "liquidacao", "valor_liquidado"),
            new Coluna("pago", true, "pagamento", "valor_pago"))),

    /** Uma linha por fonte de receita. Do municipio inteiro: nao pertence a nenhuma secretaria. */
    ARRECADACAO(false, List.of(
            new Coluna("fonte", true, "receita", "fonte_de_receita", "fonte_receita"),
            new Coluna("previsao_anual", true, "previsao", "previsao_atualizada", "orcamento_anual"),
            new Coluna("meta_mes", true, "meta", "meta_mensal"),
            new Coluna("arrecadado_mes", true, "arrecadado", "realizado_mes", "arrecadacao_mes"),
            new Coluna("acumulado", true, "acumulado_ano", "realizado_acumulado", "arrecadado_acumulado"),
            new Coluna("acumulado_ano_anterior", false, "ano_anterior", "acumulado_anterior"),
            new Coluna("lancado_mes", false, "lancado", "valor_lancado", "lancamento_mes"))),

    /**
     * Uma linha por origem de recurso (saldo em caixa). A coluna opcional obrigacoes_a_pagar e do municipio (um valor
     * por competencia): se vier preenchida, tem de ser igual em todas as linhas em que aparece.
     */
    CAIXA(false, List.of(
            new Coluna("origem", true, "origem_recurso", "fonte_recurso", "conta"),
            new Coluna("vinculado", true, "recurso_vinculado", "vinculada"),
            new Coluna("saldo", true, "saldo_caixa", "saldo_final", "valor"),
            new Coluna("obrigacoes_a_pagar", false, "obrigacoes", "restos_a_pagar", "a_pagar"))),

    /** Uma linha por area (educacao, saude...): minimo exigido e percentual aplicado, em %. */
    MINIMOS(false, List.of(
            new Coluna("area", true, "area_minimo", "funcao"),
            new Coluna("fundamento", true, "base_legal", "fundamento_legal"),
            new Coluna("minimo_pct", true, "minimo", "percentual_minimo", "minimo_exigido"),
            new Coluna("aplicado_pct", true, "aplicado", "percentual_aplicado", "aplicacao"))),

    /**
     * Estoque da divida ativa, agregado: uma linha por tributo x faixa de atraso x bairro/regiao. Do municipio inteiro.
     * A faixa aceita o codigo (ATE_90_DIAS, 91_A_180_DIAS, 181_A_365_DIAS, ACIMA_365_DIAS) ou o texto ("até 90 dias",
     * "91 a 180", "acima de 365"). Sem dado nominal: nada de contribuinte, CPF/CNPJ ou imovel.
     */
    DIVIDA_ATIVA(false, List.of(
            new Coluna("tributo", true, "tipo_tributo", "imposto", "tipo"),
            new Coluna("faixa_atraso", true, "faixa", "faixa_de_atraso", "atraso"),
            new Coluna("bairro", true, "regiao", "localidade", "bairro_regiao"),
            new Coluna("qtd_inscricoes", true, "quantidade", "inscricoes", "qtd", "numero_inscricoes"),
            new Coluna("saldo_aberto", true, "saldo", "estoque", "valor_inscrito", "saldo_devedor"),
            new Coluna("recuperado", false, "valor_recuperado", "recuperacao", "recuperado_mes")));

    private final boolean porSecretaria;
    private final List<Coluna> colunas;

    ModuloCarga(boolean porSecretaria, List<Coluna> colunas) {
        this.porSecretaria = porSecretaria;
        this.colunas = colunas;
    }

    /** true: cada linha pertence a uma secretaria (e a carga e limitada pelo escopo do usuario). */
    public boolean porSecretaria() {
        return porSecretaria;
    }

    public List<Coluna> colunas() {
        return colunas;
    }

    public record Coluna(String nome, boolean obrigatoria, List<String> sinonimos) {
        Coluna(String nome, boolean obrigatoria, String... sinonimos) {
            this(nome, obrigatoria, List.of(sinonimos));
        }
    }
}
