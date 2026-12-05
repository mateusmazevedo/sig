package br.com.aetos.sig.shared.tenant;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.orm.jpa.JpaTransactionManager;

/** Substitui o gerenciador de transacao padrao do Boot pelo que aplica o tenant no banco. */
@Configuration
class RlsTransactionConfig {

    @Bean
    JpaTransactionManager transactionManager(EntityManagerFactory emf) {
        return new TenantAwareJpaTransactionManager(emf);
    }
}
