package br.com.aetos.sig.contrato;

import br.com.aetos.sig.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Aditivo contratual. Quando fica VIGENTE, a trigger fn_aditivo_aplicar valida o limite do art. 125
 * e atualiza o contrato; depois de salvar, releia o contrato com EntityManager.refresh.
 */
@Entity
@Table(name = "aditivo_contrato")
@Getter
@Setter
@NoArgsConstructor
public class AditivoContrato extends BaseEntity {

    public enum Tipo { ACRESCIMO, SUPRESSAO, PRORROGACAO, REEQUILIBRIO }

    public enum Status { RASCUNHO, VIGENTE, CANCELADO }

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "contrato_id", nullable = false, updatable = false)
    private Contrato contrato;

    @Column(name = "numero_aditivo", nullable = false, updatable = false)
    private short numeroAditivo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private Tipo tipo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.RASCUNHO;

    @Column(name = "valor_variacao", nullable = false, precision = 15, scale = 2)
    private BigDecimal valorVariacao = BigDecimal.ZERO;

    @Column(name = "nova_vigencia_fim")
    private LocalDate novaVigenciaFim;

    /** Preenchido pela trigger (permite desfazer a prorrogacao ao cancelar). */
    @Column(name = "vigencia_fim_anterior", insertable = false, updatable = false)
    private LocalDate vigenciaFimAnterior;

    @Column(name = "data_assinatura")
    private LocalDate dataAssinatura;

    @Column(name = "data_publicacao_pncp")
    private LocalDate dataPublicacaoPncp;

    @Column(nullable = false, columnDefinition = "text")
    private String justificativa;

    @Column(name = "base_legal", length = 120)
    private String baseLegal;
}
