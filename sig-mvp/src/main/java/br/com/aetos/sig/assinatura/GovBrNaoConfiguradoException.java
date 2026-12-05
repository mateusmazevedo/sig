package br.com.aetos.sig.assinatura;

/** O Gov.br (ou a cadeia ICP-Brasil) ainda nao esta configurado neste ambiente. Vira 503 com o motivo. */
public class GovBrNaoConfiguradoException extends RuntimeException {

    public GovBrNaoConfiguradoException(String motivo) {
        super(motivo);
    }
}
