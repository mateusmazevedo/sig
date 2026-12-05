package br.com.aetos.sig.assinatura;

import java.time.Instant;

/**
 * Contrato com o OAuth do Gov.br (login e consentimento do signatario).
 *
 * O fluxo e o authorization code: a URL de autorizacao leva o signatario ao Gov.br; o Gov.br devolve o
 * navegador ao callback do municipio com ?code&state; o code e trocado por token aqui.
 * Implementacao: {@link GovBrOAuthHttpClient}. Sem credenciais, todas as chamadas lancam
 * {@link GovBrNaoConfiguradoException}.
 */
public interface GovBrOAuthClient {

    /** URL para onde o navegador do signatario vai. O estado deve vir de {@link GovBrEstadoOAuth#gerar}. */
    String urlAutorizacao(String subdominio, String estado);

    /** Troca o code do callback pelo token de acesso. Nunca loga o code nem o token. */
    TokenGovBr trocarCodigo(String subdominio, String codigo);

    /** Token de acesso. O refresh token nao e guardado nesta fase. */
    record TokenGovBr(String accessToken, Instant expiraEm) {}
}
