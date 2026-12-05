package br.com.aetos.sig.auth;

import lombok.Getter;

/** 429: conta bloqueada por excesso de tentativas. Informa em quanto tempo tentar de novo. */
@Getter
public class ContaBloqueadaException extends RuntimeException {

    private final long tentarNovamenteEmSegundos;

    public ContaBloqueadaException(long tentarNovamenteEmSegundos) {
        super("Muitas tentativas. Tente novamente em alguns minutos.");
        this.tentarNovamenteEmSegundos = tentarNovamenteEmSegundos;
    }
}
