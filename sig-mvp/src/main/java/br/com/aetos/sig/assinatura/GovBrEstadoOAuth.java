package br.com.aetos.sig.assinatura;

import br.com.aetos.sig.auth.DominioResolver;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;

/**
 * Parametro "state" do OAuth do Gov.br, sem guardar nada no servidor.
 *
 * Formato: base64url("subdominio|expiraEmEpochSegundos|nonce") + "." + base64url(HMAC-SHA256(parte1)).
 * A chave e o client secret do integrador. No callback, a assinatura e conferida em tempo constante, a validade
 * e checada e so entao o subdominio (que escolhe o redirect_uri) e usado. Um state forjado ou vencido vira 403.
 *
 * Limitacao conhecida: nao e de uso unico. Dentro dos 10 min, um state capturado poderia ser reapresentado;
 * a troca do code ja e de uso unico no Gov.br, o que limita o estrago. Uso unico exige tabela de estados.
 */
@Component
public class GovBrEstadoOAuth {

    static final Duration VALIDADE = Duration.ofMinutes(10);
    private static final String ALGORITMO = "HmacSHA256";
    private static final SecureRandom ALEATORIO = new SecureRandom();
    private static final Base64.Encoder CODIFICADOR = Base64.getUrlEncoder().withoutPadding();

    private final GovBrProperties propriedades;
    private final Clock clock;

    public GovBrEstadoOAuth(GovBrProperties propriedades, Clock clock) {
        this.propriedades = propriedades;
        this.clock = clock;
    }

    /** O que o state carrega: o municipio (escolhe o redirect_uri) e, se houver, o lote de assinatura da sessao. */
    public record Estado(String subdominio, java.util.UUID loteId) {}

    public String gerar(String subdominio) {
        return gerar(subdominio, null);
    }

    /** State amarrado a um lote: o retorno do Gov.br so consolida ESTE lote. */
    public String gerar(String subdominio, java.util.UUID loteId) {
        if (!DominioResolver.valido(subdominio)) {
            throw new IllegalArgumentException("subdominio invalido para o estado OAuth");
        }
        byte[] nonce = new byte[16];
        ALEATORIO.nextBytes(nonce);
        long expiraEm = clock.instant().plus(VALIDADE).getEpochSecond();
        String payload = subdominio + "|" + expiraEm + "|" + CODIFICADOR.encodeToString(nonce) + (loteId == null ? "" : "|" + loteId);
        String corpo = CODIFICADOR.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        return corpo + "." + assinar(corpo);
    }

    /** @return o subdominio do municipio a que o estado pertence; 403 se o estado nao for confiavel ou tiver vencido */
    public String validarEDevolverSubdominio(String estado) {
        return validar(estado).subdominio();
    }

    /** Igual a {@link #validarEDevolverSubdominio}, devolvendo tambem o lote a que o estado esta amarrado (ou null). */
    public Estado validar(String estado) {
        if (estado == null || estado.isBlank()) {
            throw estadoInvalido();
        }
        int separador = estado.lastIndexOf('.');
        if (separador <= 0 || separador == estado.length() - 1) {
            throw estadoInvalido();
        }
        String corpo = estado.substring(0, separador);
        String assinatura = estado.substring(separador + 1);
        byte[] esperada = assinar(corpo).getBytes(StandardCharsets.US_ASCII);
        if (!MessageDigest.isEqual(esperada, assinatura.getBytes(StandardCharsets.US_ASCII))) {
            throw estadoInvalido();
        }

        String payload;
        try {
            payload = new String(Base64.getUrlDecoder().decode(corpo), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw estadoInvalido();
        }
        String[] partes = payload.split("\\|", 4);
        if (partes.length < 3 || !DominioResolver.valido(partes[0])) {
            throw estadoInvalido();
        }
        long expiraEm;
        try {
            expiraEm = Long.parseLong(partes[1]);
        } catch (NumberFormatException e) {
            throw estadoInvalido();
        }
        if (clock.instant().getEpochSecond() > expiraEm) {
            throw new AccessDeniedException("estado OAuth vencido; inicie a autorizacao novamente");
        }
        java.util.UUID lote = null;
        if (partes.length == 4) {
            try {
                lote = java.util.UUID.fromString(partes[3]);
            } catch (IllegalArgumentException e) {
                throw estadoInvalido();
            }
        }
        return new Estado(partes[0], lote);
    }

    private String assinar(String corpo) {
        if (propriedades.clientSecret().isEmpty()) {
            throw new GovBrNaoConfiguradoException(propriedades.motivoNaoConfigurado());
        }
        try {
            Mac mac = Mac.getInstance(ALGORITMO);
            mac.init(new SecretKeySpec(propriedades.clientSecret().getBytes(StandardCharsets.UTF_8), ALGORITMO));
            return CODIFICADOR.encodeToString(mac.doFinal(corpo.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 indisponivel na JVM", e);
        }
    }

    private static AccessDeniedException estadoInvalido() {
        return new AccessDeniedException("estado OAuth invalido");
    }
}
