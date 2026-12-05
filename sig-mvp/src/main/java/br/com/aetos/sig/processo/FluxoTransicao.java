package br.com.aetos.sig.processo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Map;
import java.util.UUID;

/**
 * Uma aresta do fluxo: de status_atual, pela acao, para proximo_status.
 *
 * SEM @TenantId, de proposito: o fluxo PADRAO do SIG tem tenant_id NULL e @TenantId nao admite nulo (alem de
 * injetar "tenant_id = ?" e esconder o padrao). O isolamento vem do RLS do banco: todo municipio le o padrao
 * e o proprio fluxo; so escreve no proprio. Somente leitura nesta fase (@Immutable).
 */
@Entity
@Table(name = "fluxo_transicao")
@Immutable
@Getter
public class FluxoTransicao {

    @Id
    private UUID id;

    /** NULL = fluxo padrao do SIG. */
    @Column(name = "tenant_id")
    private UUID tenantId;

    @Column(nullable = false, length = 40)
    private String tipo;

    @Column(name = "status_atual", nullable = false, length = 40)
    private String statusAtual;

    @Column(nullable = false, length = 40)
    private String acao;

    @Column(name = "proximo_status", nullable = false, length = 40)
    private String proximoStatus;

    /** {"campo","op","valor"}: avaliada pelo Java (Fase B). O banco so garante que a aresta existe. */
    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, Object> condicao;

    @Column(name = "papel_exigido", length = 30)
    private String papelExigido;

    @Column(name = "mesa_destino", length = 60)
    private String mesaDestino;

    @Column(name = "sla_horas")
    private Integer slaHoras;

    @Column(name = "sla_horas_vip")
    private Integer slaHorasVip;

    public boolean ehPadrao() {
        return tenantId == null;
    }
}
