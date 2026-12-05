package br.com.aetos.sig.contrato;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import br.com.aetos.sig.shared.error.ConflitoException;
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
import java.time.Instant;
import java.time.LocalDate;

/**
 * Comprovante mensal de regularidade trabalhista de empresa terceirizada.
 * A nota fiscal do contrato so segue para liquidacao quando GFIP, INSS e FGTS
 * da competencia estao VALIDADO (ver vw_competencia_pagamento).
 */
@Entity
@Table(name = "comprovante_terceirizada")
@Getter
@Setter
@NoArgsConstructor
public class ComprovanteTerceirizada extends BaseEntity {

    public enum TipoComprovante { GFIP, INSS, FGTS }

    public enum Status { PENDENTE, ENVIADO, VALIDADO, REJEITADO }

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "contrato_id", nullable = false, updatable = false)
    private Contrato contrato;

    /** Sempre o dia 1 do mes (o banco tambem exige). */
    @Column(nullable = false, updatable = false)
    private LocalDate competencia;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_comprovante", nullable = false, updatable = false, length = 10)
    private TipoComprovante tipoComprovante;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private Status status = Status.PENDENTE;

    @Column(name = "numero_documento", length = 60)
    private String numeroDocumento;

    @Column(name = "valor_recolhido", precision = 15, scale = 2)
    private BigDecimal valorRecolhido;

    @Column(name = "qtd_colaboradores")
    private Integer qtdColaboradores;

    @Column(name = "arquivo_uri", columnDefinition = "text")
    private String arquivoUri;

    @Column(name = "arquivo_nome", length = 255)
    private String arquivoNome;

    @JdbcTypeCode(SqlTypes.CHAR)   // char(64) no banco (bpchar): o validate do Hibernate exige o tipo exato
    @Column(name = "arquivo_hash_sha256", columnDefinition = "char(64)", length = 64)
    private String arquivoHashSha256;

    @Column(name = "enviado_em")
    private Instant enviadoEm;

    @Column(name = "enviado_por", length = 100)
    private String enviadoPor;

    @Column(name = "validado_em")
    private Instant validadoEm;

    @Column(name = "validado_por", length = 100)
    private String validadoPor;

    @Column(name = "motivo_rejeicao", columnDefinition = "text")
    private String motivoRejeicao;

    public void setCompetencia(LocalDate qualquerDiaDoMes) {
        this.competencia = qualquerDiaDoMes.withDayOfMonth(1);
    }

    // ---------------------------------------------------------------- fluxo de validacao

    /** Terceirizada anexa (ou reenvia, apos rejeicao) o comprovante. */
    public void registrarEnvio(String uri, String nomeArquivo, String hashSha256,
                               String usuario, Instant agora) {
        if (status == Status.VALIDADO) {
            throw new ConflitoException("Comprovante ja validado; nao pode ser substituido");
        }
        this.arquivoUri = uri;
        this.arquivoNome = nomeArquivo;
        this.arquivoHashSha256 = hashSha256;
        this.enviadoPor = usuario;
        this.enviadoEm = agora;
        this.status = Status.ENVIADO;
        this.motivoRejeicao = null;
        this.validadoPor = null;
        this.validadoEm = null;
    }

    /** Fiscal do contrato valida o documento. */
    public void validar(String fiscal, Instant agora) {
        exigirStatus(Status.ENVIADO, "validar");
        this.status = Status.VALIDADO;
        this.validadoPor = fiscal;
        this.validadoEm = agora;
        this.motivoRejeicao = null;
    }

    public void rejeitar(String fiscal, String motivo, Instant agora) {
        exigirStatus(Status.ENVIADO, "rejeitar");
        if (motivo == null || motivo.isBlank()) {
            throw new IllegalArgumentException("Informe o motivo da rejeicao");
        }
        this.status = Status.REJEITADO;
        this.validadoPor = fiscal;
        this.validadoEm = agora;
        this.motivoRejeicao = motivo;
    }

    public boolean isValidado() {
        return status == Status.VALIDADO;
    }

    private void exigirStatus(Status esperado, String acao) {
        if (status != esperado) {
            throw new ConflitoException(
                    "Nao e possivel " + acao + " um comprovante com status " + status);
        }
    }
}
