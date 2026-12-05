package br.com.aetos.sig.shared.error;

import java.util.UUID;

/**
 * 404. Tambem e o que o cliente recebe ao pedir recurso de OUTRO tenant: o RLS torna a linha
 * invisivel, entao "nao existe" e "e de outro municipio" sao indistinguiveis (de proposito:
 * responder 403 revelaria a existencia do recurso alheio).
 */
public class RecursoNaoEncontradoException extends RuntimeException {

    public RecursoNaoEncontradoException(String recurso, UUID id) {
        super(recurso + " " + id + " nao encontrado");
    }

    public RecursoNaoEncontradoException(String mensagem) {
        super(mensagem);
    }
}
