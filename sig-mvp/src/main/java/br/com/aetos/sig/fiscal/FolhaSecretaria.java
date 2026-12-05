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
 * Folha de pagamento da competencia por secretaria (agregado, sem dado nominal). Somente leitura: o sig_app so tem SELECT (V14) e a carga vem da integracao contabil.
 * O municipio e filtrado pelo Hibernate (@TenantId) e, de novo, pelo RLS do banco.
 */
@Entity
@Immutable
@Table(name = "fiscal_folha_secretaria")
@Getter
@NoArgsConstructor
public class FolhaSecretaria extends BaseEntity {

    @Column(nullable = false, updatable = false)
    private LocalDate competencia;

    /** Secretaria dona da linha (so leitura aqui; a carga grava pelo JdbcTemplate com o secretaria_id). */
    @jakarta.persistence.ManyToOne(fetch = jakarta.persistence.FetchType.LAZY, optional = false)
    @jakarta.persistence.JoinColumn(name = "secretaria_id", nullable = false, insertable = false, updatable = false)
    private br.com.aetos.sig.secretaria.Secretaria secretaria;

    @Column(name = "secretaria_id", nullable = false, insertable = false, updatable = false)
    private java.util.UUID secretariaId;

    @Column(nullable = false)
    private int servidores;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal bruto;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal encargos;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal liquido;

    @Column(nullable = false, name = "bruto_mes_anterior", precision = 15, scale = 2)
    private BigDecimal brutoMesAnterior;
}
