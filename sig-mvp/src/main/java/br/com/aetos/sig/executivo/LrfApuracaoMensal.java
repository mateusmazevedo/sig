package br.com.aetos.sig.executivo;

import br.com.aetos.sig.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Apuracao mensal da despesa com pessoal: valores acumulados dos ULTIMOS 12 MESES ate a competencia.
 * A coluna percentual_pessoal do banco e gerada e nao e mapeada: o percentual e calculado no service
 * com a mesma conta, para nao depender de reler a linha.
 */
@Entity
@Table(name = "lrf_apuracao_mensal")
@Getter
@Setter
@NoArgsConstructor
public class LrfApuracaoMensal extends BaseEntity {

    @Column(nullable = false, updatable = false)
    private LocalDate competencia;

    @Column(name = "rcl_12m", nullable = false, precision = 15, scale = 2)
    private BigDecimal rcl12m;

    @Column(name = "despesa_pessoal_12m", nullable = false, precision = 15, scale = 2)
    private BigDecimal despesaPessoal12m;

    @Column(nullable = false, length = 60)
    private String fonte;
}
