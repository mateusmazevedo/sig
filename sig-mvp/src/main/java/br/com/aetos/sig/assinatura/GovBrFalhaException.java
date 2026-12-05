package br.com.aetos.sig.assinatura;

/** O Gov.br respondeu mal ou ficou indisponivel. Vira 502; a mensagem nunca traz credencial nem URL. */
public class GovBrFalhaException extends RuntimeException {

    public GovBrFalhaException(String mensagem) {
        super(mensagem);
    }
}
