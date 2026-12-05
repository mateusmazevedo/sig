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
 * Aplicacao em ensino e saude contra o piso constitucional. Somente leitura: o sig_app so tem SELECT (V14) e a carga vem da integracao contabil.
 * O municipio e filtrado pelo Hibernate (@TenantId) e, de novo, pelo RLS do banco.
 */
@Entity
@Immutable
@Table(name = "fiscal_minimo_constitucional")
@Getter
@NoArgsConstructor
public class MinimoConstitucional extends BaseEntity {

    @Column(nullable = false, updatable = false)
    private LocalDate competencia;

    @Column(nullable = false, length = 120)
    private String area;

    @Column(nullable = false, length = 80)
    private String fundamento;

    @Column(nullable = false, name = "minimo_pct", precision = 5, scale = 2)
    private BigDecimal minimoPct;

    @Column(nullable = false, name = "aplicado_pct", precision = 5, scale = 2)
    private BigDecimal aplicadoPct;
}
