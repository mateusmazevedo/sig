package br.com.aetos.sig.contrato;

import br.com.aetos.sig.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

@Entity
@Table(name = "contrato")
@Getter
@Setter
@NoArgsConstructor
public class Contrato extends BaseEntity {

    public enum Modalidade {
        PREGAO, CONCORRENCIA, CONCURSO, LEILAO, DIALOGO_COMPETITIVO,
        DISPENSA, INEXIGIBILIDADE, ADESAO_ATA_REGISTRO_PRECOS
    }

    public enum TipoObjeto {
        SERVICO_CONTINUO, SERVICO_NAO_CONTINUO, OBRA, COMPRA, REFORMA_EDIFICIO_EQUIPAMENTO
    }

    public enum Status { RASCUNHO, VIGENTE, SUSPENSO, ENCERRADO, RESCINDIDO }

    /** Regua de alerta de aditivos, proporcional ao limite (25% => alertas em 20% e 23%). */
    public enum NivelAlertaAditivo { NORMAL, ATENCAO, CRITICO, ESGOTADO }

    private static final BigDecimal CEM = BigDecimal.valueOf(100);
    private static final BigDecimal LIMIAR_ATENCAO = new BigDecimal("0.80");
    private static final BigDecimal LIMIAR_CRITICO = new BigDecimal("0.92");

    @Column(nullable = false, length = 30)
    private String numero;

    @Column(nullable = false)
    private short ano;

    @Column(name = "processo_numero", length = 40)
    private String processoNumero;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private Modalidade modalidade;

    @Column(nullable = false, columnDefinition = "text")
    private String objeto;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_objeto", nullable = false, length = 40)
    private TipoObjeto tipoObjeto;

    /** Liga o bloqueio de pagamento por comprovacao trabalhista (Lei 14.133/21, art. 121, par. 3). */
    @Column(name = "mao_de_obra_dedicada", nullable = false)
    private boolean maoDeObraDedicada;

    @Column(name = "secretaria_codigo", nullable = false, length = 20)
    private String secretariaCodigo;

    /** Vinculo com o cadastro de secretarias (nulo se o codigo ainda nao esta cadastrado). */
    @Column(name = "secretaria_id")
    private java.util.UUID secretariaId;

    @Column(name = "secretaria_nome", nullable = false, length = 150)
    private String secretariaNome;

    @Column(name = "fornecedor_cnpj", nullable = false, length = 14)
    private String fornecedorCnpj;

    @Column(name = "fornecedor_razao_social", nullable = false, length = 200)
    private String fornecedorRazaoSocial;

    @Column(name = "valor_inicial", nullable = false, precision = 15, scale = 2)
    private BigDecimal valorInicial;

    // Os quatro campos abaixo sao mantidos pela trigger de aditivo_contrato.
    // updatable = false evita que uma entidade desatualizada sobrescreva o valor correto;
    // apos registrar um aditivo, use EntityManager.refresh(contrato) para reler.
    @Column(name = "valor_atual", nullable = false, updatable = false, precision = 15, scale = 2)
    private BigDecimal valorAtual;

    @Column(name = "acrescimo_acumulado", nullable = false, updatable = false, precision = 15, scale = 2)
    private BigDecimal acrescimoAcumulado;

    @Column(name = "supressao_acumulada", nullable = false, updatable = false, precision = 15, scale = 2)
    private BigDecimal supressaoAcumulada;

    @Column(name = "vigencia_fim_atual", nullable = false, updatable = false)
    private LocalDate vigenciaFimAtual;

    /** Congelado na assinatura a partir do tenant e do tipo de objeto (25% ou 50%). */
    @Column(name = "limite_acrescimo_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal limiteAcrescimoPct;

    @Column(name = "data_assinatura", nullable = false)
    private LocalDate dataAssinatura;

    @Column(name = "vigencia_inicio", nullable = false)
    private LocalDate vigenciaInicio;

    @Column(name = "vigencia_fim_original", nullable = false)
    private LocalDate vigenciaFimOriginal;

    /** Art. 106 (ate 5 anos) / art. 107 (ate 10 anos), calculado pelo servico de aplicacao. */
    @Column(name = "vigencia_maxima_legal")
    private LocalDate vigenciaMaximaLegal;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.VIGENTE;

    @Column(name = "gestor_usuario", length = 100)
    private String gestorUsuario;

    @Column(name = "fiscal_usuario", length = 100)
    private String fiscalUsuario;

    @Column(name = "pncp_id", length = 60)
    private String pncpId;

    @PrePersist
    void inicializarSaldos() {
        if (valorAtual == null) valorAtual = valorInicial;
        if (acrescimoAcumulado == null) acrescimoAcumulado = BigDecimal.ZERO;
        if (supressaoAcumulada == null) supressaoAcumulada = BigDecimal.ZERO;
        if (vigenciaFimAtual == null) vigenciaFimAtual = vigenciaFimOriginal;
    }

    // ---------------------------------------------------------------- regras de dominio

    /** Mesma conta do banco: round(valor_inicial * pct / 100, 2). */
    public BigDecimal limiteAcrescimoValor() {
        return valorInicial.multiply(limiteAcrescimoPct).divide(CEM, 2, RoundingMode.HALF_UP);
    }

    public BigDecimal saldoAcrescimo() {
        return limiteAcrescimoValor().subtract(acrescimoAcumulado).max(BigDecimal.ZERO);
    }

    public boolean comportaAcrescimo(BigDecimal valor) {
        return valor.signum() > 0 && valor.compareTo(saldoAcrescimo()) <= 0;
    }

    public NivelAlertaAditivo nivelAlertaAditivo() {
        BigDecimal limite = limiteAcrescimoValor();
        if (limite.signum() == 0) return NivelAlertaAditivo.ESGOTADO;
        BigDecimal uso = acrescimoAcumulado.divide(limite, 4, RoundingMode.HALF_UP);
        if (uso.compareTo(BigDecimal.ONE) >= 0) return NivelAlertaAditivo.ESGOTADO;
        if (uso.compareTo(LIMIAR_CRITICO) >= 0) return NivelAlertaAditivo.CRITICO;
        if (uso.compareTo(LIMIAR_ATENCAO) >= 0) return NivelAlertaAditivo.ATENCAO;
        return NivelAlertaAditivo.NORMAL;
    }

    public long diasParaVencimento(LocalDate hoje) {
        return ChronoUnit.DAYS.between(hoje, vigenciaFimAtual);
    }

    /** Alimenta as faixas de 90, 60 e 30 dias da rotina n8n. */
    public boolean venceEmAte(int dias, LocalDate hoje) {
        long restantes = diasParaVencimento(hoje);
        return restantes >= 0 && restantes <= dias;
    }

    public boolean exigeComprovacaoTrabalhista() {
        return maoDeObraDedicada;
    }
}
