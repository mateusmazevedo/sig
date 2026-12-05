package br.com.aetos.sig.assinatura;

import java.util.List;
import java.util.UUID;

/**
 * Contrato com a API de assinatura do Gov.br: envio do lote autorizado e recebimento do pacote PKCS#7 de cada item.
 * So e chamado depois que o lote foi revalidado (ver LoteAssinaturaService.autorizar) e o signatario autorizou
 * pelo OAuth. Implementacao: {@link GovBrAssinaturaHttpClient}.
 */
public interface GovBrAssinaturaClient {

    /**
     * @return o identificador do lote no Gov.br, para acompanhar a assinatura depois
     */
    String enviarLote(String subdominio, UUID loteId, List<ItemEnvio> itens, String accessToken);

    /** @param hashDocumento SHA-256 hex do documento na versao enfileirada */
    record ItemEnvio(String referencia, String hashDocumento) {}
}
