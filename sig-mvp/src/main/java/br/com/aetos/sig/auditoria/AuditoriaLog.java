package br.com.aetos.sig.auditoria;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/**
 * Linha da trilha de auditoria: SOMENTE LEITURA pela JPA (quem grava e o {@link AuditoriaService}, por JDBC).
 * O banco ainda recusa UPDATE e DELETE (trigger fn_auditoria_imutavel) e o RLS isola o municipio.
 */
@Entity
@Immutable
@Table(name = "auditoria_log")
@Getter
public class AuditoriaLog {

    @Id
    private UUID id;

    @TenantId
    @Column(name = "tenant_id", nullable = false, insertable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false, insertable = false, updatable = false, length = 40)
    private String acao;

    @Column(nullable = false, insertable = false, updatable = false, length = 40)
    private String entidade;

    @Column(name = "entidade_id", insertable = false, updatable = false)
    private UUID entidadeId;

    @Column(name = "usuario_id", insertable = false, updatable = false)
    private UUID usuarioId;

    @Column(name = "usuario_email", insertable = false, updatable = false, length = 254)
    private String usuarioEmail;

    @Column(insertable = false, updatable = false, length = 500)
    private String detalhe;

    @Column(name = "data_hora", nullable = false, insertable = false, updatable = false)
    private Instant dataHora;
}
