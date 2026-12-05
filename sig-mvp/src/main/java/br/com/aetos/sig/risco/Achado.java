package br.com.aetos.sig.risco;

import java.util.Map;

/**
 * Um achado do Escudo de Risco: o que a regra encontrou, em linguagem de gestor.
 *
 * @param regra          codigo estavel da regra (ex.: LIMITE_ADITIVO), para o front e para auditoria
 * @param nivel          AMARELO (atencao) ou VERMELHO (bloqueia o enfileiramento); regra sem achado nao devolve nada
 * @param titulo         frase curta e direta
 * @param detalhe        a conta feita, em uma ou duas frases
 * @param fundamento     base legal (ex.: Lei 14.133/2021, art. 125)
 * @param metricas       numeros que sustentam o achado (percentuais, valores) para o front desenhar
 */
public record Achado(String regra, NivelRisco nivel, String titulo, String detalhe, String fundamento,
                     Map<String, Object> metricas) {}
