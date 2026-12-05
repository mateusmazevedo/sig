package br.com.aetos.sig.processo;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import br.com.aetos.sig.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;

import java.time.Instant;
import java.util.UUID;

/**
 * Um processo eletronico. O status NAO e decidido por esta classe: o banco (trigger fn_processo_guarda) so
 * aceita mudancas que existem em fluxo_transicao, grava o historico e reinicia o relogio da mesa.
 *
 * Para tramitar, use {@link #solicitarTramitacao}; depois de salvar, releia o processo com
 * EntityManager.refresh (a trigger altera mesa_atual, entrou_na_mesa_em, prazo_final e limpa a acao).
 *
 * @DynamicUpdate: o UPDATE leva so as colunas alteradas (a trigger e BEFORE UPDATE OF status_atual).
 */
@Entity
@Table(name = "processo")
@DynamicUpdate
@Getter
@Setter
@NoArgsConstructor
public class Processo extends BaseEntity {

    public enum Prioridade { NORMAL, VIP }

    // identidade: imutavel (o banco tambem recusa mudar tipo e numero)
    @Column(nullable = false, updatable = false, length = 30)
    private String numero;

    @Column(nullable = false, updatable = false, length = 40)
    private String tipo;

    @Column(nullable = false, length = 300)
    private String assunto;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Prioridade prioridade = Prioridade.NORMAL;

    @Column(name = "status_atual", nullable = false, length = 40)
    @Setter(AccessLevel.NONE)
    private String statusAtual;

    /** Quem a muda e a trigger: aqui so se informa a mesa INICIAL, na abertura. */
    @Column(name = "mesa_atual", nullable = false, updatable = false, length = 60)
    private String mesaAtual;

    /** Relogio da mesa: preenchido e reiniciado pelo banco. */
    @Column(name = "entrou_na_mesa_em", insertable = false, updatable = false)
    private Instant entrouNaMesaEm;

    /** Calculado pela trigger a partir do SLA do status. */
    @Column(name = "prazo_final", insertable = false, updatable = false)
    private Instant prazoFinal;

    @Column(name = "versao_documento", nullable = false)
    private int versaoDocumento = 1;

    @JdbcTypeCode(SqlTypes.CHAR)   // char(64) no banco (bpchar): o validate do Hibernate exige o tipo exato
    @Column(name = "hash_documento", length = 64, columnDefinition = "char(64)")
    private String hashDocumento;

    /** Pedido de tramitacao, consumido (zerado) pela trigger quando o status muda. */
    @Column(name = "acao_pendente", length = 40)
    @Setter(AccessLevel.NONE)
    private String acaoPendente;

    @Column(name = "ator_pendente")
    @Setter(AccessLevel.NONE)
    private UUID atorPendente;

    /** Contrato a que o processo se refere (aditivos, reequilibrios); o Escudo de Risco o confere. Opcional. */
    @Column(name = "contrato_id")
    private UUID contratoId;

    /** Quanto esta em jogo neste processo (ex.: o valor do acrescimo do aditivo). Opcional. */
    @Column(name = "valor_envolvido", precision = 15, scale = 2)
    private java.math.BigDecimal valorEnvolvido;

    /** Motivo informado por quem tramita (ex.: ao devolver); a trigger o grava no historico e o zera. */
    @Column(name = "motivo_pendente", length = 500)
    @Setter(AccessLevel.NONE)
    private String motivoPendente;

    /** Status de abertura (so na criacao; depois so a trigger muda o status). */
    public void iniciarEm(String statusInicial) {
        if (statusAtual != null) {
            throw new IllegalStateException("O processo ja tem status; use solicitarTramitacao");
        }
        this.statusAtual = statusInicial;
    }

    /** Pede a mudanca de status. Quem valida de verdade e a trigger do banco. */
    public void solicitarTramitacao(String novoStatus, String acao, UUID ator, String motivo) {
        this.statusAtual = novoStatus;
        this.acaoPendente = acao;
        this.atorPendente = ator;
        this.motivoPendente = motivo;
    }
}
