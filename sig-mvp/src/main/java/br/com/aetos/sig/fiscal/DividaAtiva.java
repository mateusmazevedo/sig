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
 * Estoque da divida ativa, agregado por tributo x faixa de atraso x bairro. Somente leitura pela JPA (a carga grava
 * por JDBC, em upsert). Nada nominal. O municipio e filtrado pelo @TenantId e, de novo, pelo RLS.
 */
@Entity
@Immutable
@Table(name = "divida_ativa")
@Getter
@NoArgsConstructor
public class DividaAtiva extends BaseEntity {

    @Column(nullable = false, updatable = false)
    private LocalDate competencia;

    @Column(nullable = false, length = 30)
    private String tributo;

    @Column(nullable = false, name = "faixa_atraso", length = 20)
    private String faixaAtraso;

    @Column(nullable = false, length = 80)
    private String bairro;

    @Column(nullable = false, name = "qtd_inscricoes")
    private int qtdInscricoes;

    @Column(nullable = false, name = "saldo_aberto", precision = 15, scale = 2)
    private BigDecimal saldoAberto;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal recuperado;
}
