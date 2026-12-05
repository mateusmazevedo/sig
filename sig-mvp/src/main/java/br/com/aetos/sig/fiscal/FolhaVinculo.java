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
 * Folha da competencia por tipo de vinculo (agregado). Somente leitura: o sig_app so tem SELECT (V14) e a carga vem da integracao contabil.
 * O municipio e filtrado pelo Hibernate (@TenantId) e, de novo, pelo RLS do banco.
 */
@Entity
@Immutable
@Table(name = "fiscal_folha_vinculo")
@Getter
@NoArgsConstructor
public class FolhaVinculo extends BaseEntity {

    @Column(nullable = false, updatable = false)
    private LocalDate competencia;

    @Column(nullable = false, length = 80)
    private String vinculo;

    @Column(nullable = false)
    private int servidores;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal bruto;
}
