package br.com.aetos.sig.escalonamento;

import br.com.aetos.sig.shared.tenant.TenantCatalogoRepository;
import br.com.aetos.sig.shared.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.UUID;

/**
 * Scanner Preditivo: a cada 5 minutos, percorre os municipios ativos e procura processos parados alem do limite.
 *
 * Cada municipio roda na sua propria transacao, com o tenant definido: a falha de um nao derruba os outros, e o
 * RLS isola cada varredura. O intervalo e a espera inicial vem de sig.anti-gaveta.* (application.yml).
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "sig.anti-gaveta.ativo", havingValue = "true", matchIfMissing = true)
public class EscanerAntiGaveta {

    private final TenantCatalogoRepository tenants;
    private final AntiGavetaService antiGaveta;
    private final Clock clock;

    @Scheduled(fixedDelayString = "${sig.anti-gaveta.intervalo:PT5M}",
               initialDelayString = "${sig.anti-gaveta.atraso-inicial:PT1M}")
    public void varrer() {
        for (UUID tenant : tenants.idsAtivos()) {
            varrerMunicipio(tenant);
        }
    }

    void varrerMunicipio(UUID tenant) {
        TenantContext.set(tenant);
        try {
            int emitidas = antiGaveta.varrer(clock.instant());
            if (emitidas > 0) {
                log.info("Anti-gaveta: {} cobranca(s) emitida(s) para o municipio {}", emitidas, tenant);
            }
        } catch (RuntimeException e) {
            // o proximo ciclo tenta de novo: a transacao foi desfeita, nada ficou pela metade
            log.error("Anti-gaveta: falha na varredura do municipio {}", tenant, e);
        } finally {
            TenantContext.clear();
        }
    }
}
