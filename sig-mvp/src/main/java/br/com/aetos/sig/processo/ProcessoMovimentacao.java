package br.com.aetos.sig.processo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.TenantId;
import org.hibernate.type.SqlTypes;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Historico de tramitacao: SOMENTE LEITURA para a aplicacao. Quem grava e a trigger fn_processo_guarda, e o
 * banco recusa UPDATE e DELETE (trigger + sig_app so com SELECT). @Immutable e nenhuma coluna insertable:
 * o Hibernate nem tenta escrever.
 */
@Entity
@Table(name = "processo_movimentacao")
@Immutable
@Getter
public class ProcessoMovimentacao {

    @Id
    private UUID id;

    @TenantId
    @Column(name = "tenant_id", nullable = false, insertable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "processo_id", nullable = false, insertable = false, updatable = false)
    private UUID processoId;

    @Column(name = "de_status", nullable = false, insertable = false, updatable = false, length = 40)
    private String deStatus;

    @Column(name = "para_status", nullable = false, insertable = false, updatable = false, length = 40)
    private String paraStatus;

    @Column(nullable = false, insertable = false, updatable = false, length = 40)
    private String acao;

    @Column(name = "ator_usuario_id", insertable = false, updatable = false)
    private UUID atorUsuarioId;

    @Column(name = "mesa_anterior", nullable = false, insertable = false, updatable = false, length = 60)
    private String mesaAnterior;

    @Column(name = "mesa_nova", nullable = false, insertable = false, updatable = false, length = 60)
    private String mesaNova;

    /** Quanto o processo ficou em mesaAnterior. */
    @JdbcTypeCode(SqlTypes.INTERVAL_SECOND)
    @Column(name = "tempo_na_mesa", nullable = false, insertable = false, updatable = false)
    private Duration tempoNaMesa;

    /** Motivo informado na tramitacao (obrigatorio ao devolver). */
    @Column(insertable = false, updatable = false, length = 500)
    private String motivo;

    @Column(name = "criado_em", nullable = false, insertable = false, updatable = false)
    private Instant criadoEm;
}
