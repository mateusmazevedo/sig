package br.com.aetos.sig.shared.tenant;

import org.springframework.security.access.AccessDeniedException;

import java.util.Optional;
import java.util.UUID;

/**
 * Tenant da requisicao corrente. ThreadLocal funciona com threads de plataforma e com
 * virtual threads; em codigo assincrono, propague explicitamente (ou use ScopedValue).
 */
public final class TenantContext {

    /** Sentinela que nao corresponde a nenhum tenant: sem contexto, nenhuma linha e visivel. */
    public static final UUID NENHUM = new UUID(0L, 0L);

    private static final ThreadLocal<UUID> ATUAL = new ThreadLocal<>();

    private TenantContext() {}

    public static void set(UUID tenantId) { ATUAL.set(tenantId); }

    public static Optional<UUID> current() { return Optional.ofNullable(ATUAL.get()); }

    /** Para a camada de servico: sem tenant nao ha operacao possivel (vira 403). */
    public static UUID require() {
        return current().orElseThrow(() -> new AccessDeniedException("Tenant nao identificado"));
    }

    public static void clear() { ATUAL.remove(); }
}
