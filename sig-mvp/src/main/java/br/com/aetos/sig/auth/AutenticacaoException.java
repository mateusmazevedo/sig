package br.com.aetos.sig.auth;

import lombok.Getter;

/**
 * 401. A mensagem e SEMPRE a mesma para e-mail inexistente, senha errada, conta inativa e municipio
 * desconhecido: quem erra nao descobre qual dos dados existe.
 */
@Getter
public class AutenticacaoException extends RuntimeException {

    private final String codigo;

    private AutenticacaoException(String codigo, String mensagem) {
        super(mensagem);
        this.codigo = codigo;
    }

    public static AutenticacaoException credenciaisInvalidas() {
        return new AutenticacaoException("CREDENCIAIS_INVALIDAS", "E-mail ou senha invalidos");
    }

    public static AutenticacaoException sessaoInvalida() {
        return new AutenticacaoException("SESSAO_INVALIDA", "Sessao invalida ou encerrada");
    }
}
