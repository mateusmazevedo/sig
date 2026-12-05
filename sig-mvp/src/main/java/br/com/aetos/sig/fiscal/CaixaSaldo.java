package br.com.aetos.sig.fiscal;

import br.com.aetos.sig.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Saldo de caixa por origem do recurso (vinculado ou livre). Somente leitura: o sig_app so tem SELECT (V14) e a carga vem da integracao contabil.
 * O municipio e filtrado pelo Hibernate (@TenantId) e, de novo, pelo RLS do banco.
 */
@Entity
@Immutable
@Table(name = "fiscal_caixa_saldo")
@Getter
@NoArgsConstructor
public class CaixaSaldo extends BaseEntity {

    @Column(nullable = false, updatable = false)
    private LocalDate competencia;

    @Column(nullable = false, length = 120)
    private String origem;

    @Column(nullable = false)
    private boolean vinculado;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal saldo;
}
