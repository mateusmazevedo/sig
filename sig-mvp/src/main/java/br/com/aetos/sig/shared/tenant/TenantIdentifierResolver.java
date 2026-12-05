package br.com.aetos.sig.shared.tenant;

import org.hibernate.cfg.AvailableSettings;
import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * Ensina o Hibernate 6 a descobrir o tenant da sessao. Com isso, toda entidade que tem um
 * campo @TenantId (BaseEntity) recebe automaticamente:
 *   SELECT ... FROM contrato c1_0 WHERE c1_0.tenant_id = ? AND ...
 * e o tenant_id e gravado sozinho no INSERT. Nenhum repositorio precisa filtrar.
 */
@Component
public class TenantIdentifierResolver
        implements CurrentTenantIdentifierResolver<UUID>, HibernatePropertiesCustomizer {

    @Override
    public UUID resolveCurrentTenantIdentifier() {
        return TenantContext.current().orElse(TenantContext.NENHUM);
    }

    @Override
    public boolean validateExistingCurrentSessions() {
        return true; // impede reaproveitar sessao aberta para outro tenant
    }

    @Override
    public void customize(Map<String, Object> hibernateProperties) {
        hibernateProperties.put(AvailableSettings.MULTI_TENANT_IDENTIFIER_RESOLVER, this);
    }
}
