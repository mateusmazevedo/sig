package br.com.aetos.sig.escalonamento;

import br.com.aetos.sig.shared.config.UrlSegura;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Configuracao do webhook do n8n (canal de entrega das cobrancas do Anti-Gaveta).
 *
 * Vem de variaveis de ambiente, nunca do codigo:
 *   SIG_N8N_WEBHOOK_URL  -> url do webhook (vazia = relay em espera, eventos ficam pendentes sem tentativa)
 *   SIG_N8N_TOKEN        -> segredo enviado como "Authorization: Bearer" (opcional, recomendado)
 *
 * A URL precisa ser https. Exceto em desenvolvimento: http so e aceito para localhost / 127.0.0.1.
 */
@ConfigurationProperties(prefix = "sig.anti-gaveta.n8n")
public record N8nProperties(String url, String token, Duration timeoutConexao, Duration timeoutLeitura) {

    public N8nProperties {
        url = url == null ? "" : url.trim();
        token = token == null ? "" : token.trim();
        timeoutConexao = timeoutConexao == null ? Duration.ofSeconds(3) : timeoutConexao;
        timeoutLeitura = timeoutLeitura == null ? Duration.ofSeconds(5) : timeoutLeitura;
        if (!url.isEmpty()) {
            UrlSegura.exigirHttpsOuLocal("SIG_N8N_WEBHOOK_URL", url);
        }
    }

    public boolean configurado() {
        return !url.isEmpty();
    }

    public boolean comToken() {
        return !token.isEmpty();
    }
}
