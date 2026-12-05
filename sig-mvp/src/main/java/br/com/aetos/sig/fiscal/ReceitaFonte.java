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
 * Receita arrecadada por fonte numa competencia (mes). Somente leitura: o sig_app so tem SELECT (V14) e a carga vem da integracao contabil.
 * O municipio e filtrado pelo Hibernate (@TenantId) e, de novo, pelo RLS do banco.
 */
@Entity
@Immutable
@Table(name = "fiscal_receita_fonte")
@Getter
@NoArgsConstructor
public class ReceitaFonte extends BaseEntity {

    @Column(nullable = false, updatable = false)
    private LocalDate competencia;

    @Column(nullable = false, length = 80)
    private String fonte;

    @Column(nullable = false, name = "previsao_anual", precision = 15, scale = 2)
    private BigDecimal previsaoAnual;

    @Column(nullable = false, name = "meta_mes", precision = 15, scale = 2)
    private BigDecimal metaMes;

    @Column(nullable = false, name = "arrecadado_mes", precision = 15, scale = 2)
    private BigDecimal arrecadadoMes;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal acumulado;

    @Column(nullable = false, name = "acumulado_ano_anterior", precision = 15, scale = 2)
    private BigDecimal acumuladoAnoAnterior;

    /** Lancado (cobrado) no mes; 0 = nao informado. Com arrecadado_mes fecha o "lancado vs. arrecadado". */
    @Column(nullable = false, name = "lancado_mes", precision = 15, scale = 2)
    private BigDecimal lancadoMes;
}
