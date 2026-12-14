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
     * @return o identificador do lote no Gov.br e o pacote PKCS#7 (assinatura destacada sobre o hash do documento)
     *         de cada item que foi assinado
     */
    ResultadoLote enviarLote(String subdominio, UUID loteId, List<ItemEnvio> itens, String accessToken);

    /** @param referencia id do processo (a mesma enviada em {@link ItemEnvio}); @param pacotePkcs7 bytes DER do SignedData */
    record ItemAssinado(String referencia, byte[] pacotePkcs7) {}

    record ResultadoLote(String idLote, List<ItemAssinado> itens) {}

    /** @param hashDocumento SHA-256 hex do documento na versao enfileirada */
    record ItemEnvio(String referencia, String hashDocumento) {}
}
