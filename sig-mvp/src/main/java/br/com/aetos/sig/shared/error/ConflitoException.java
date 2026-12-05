package br.com.aetos.sig.shared.error;

/** 409: o pedido conflita com o estado atual do recurso (duplicidade, transicao de estado invalida). */
public class ConflitoException extends RuntimeException {

    public ConflitoException(String mensagem) {
        super(mensagem);
    }
}
