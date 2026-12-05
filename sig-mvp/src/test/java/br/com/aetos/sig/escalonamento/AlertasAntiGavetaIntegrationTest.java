package br.com.aetos.sig.escalonamento;

import br.com.aetos.sig.IntegrationTestBase;
import br.com.aetos.sig.escalonamento.AlertasAntiGavetaDto.Alertas;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Painel de alertas do Anti-Gaveta com o banco real (RLS ativo, usuario sig_app).
 * A cobranca nasce pelo proprio {@link AntiGavetaService}, como em producao: o teste nao monta o disparo na mao.
 */
// web MOCK: o SecurityConfig exige a infraestrutura web; o scanner continua desligado, como na base
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK, properties = "sig.anti-gaveta.ativo=false")
class AlertasAntiGavetaIntegrationTest extends IntegrationTestBase {

    @Autowired
    AntiGavetaService antiGaveta;

    @Autowired
    AlertasAntiGavetaService alertas;

    private static final String STATUS = "AGUARDANDO_DECISAO_EXECUTIVA";

    private UUID processoParado(UUID tenant, String numero, Instant entrou) {
        UUID id = UUID.randomUUID();
        adminJdbc().update("""
                INSERT INTO processo (id, tenant_id, numero, tipo, assunto, prioridade, status_atual, mesa_atual, entrou_na_mesa_em)
                VALUES (?, ?, ?, 'ADITIVO', 'Aditivo de teste', 'VIP', ?, 'GABINETE', ?)
                """, id, tenant, numero, STATUS, Timestamp.from(entrou));
        return id;
    }

    private void politica(UUID tenant, int degrau, int horas, String papel) {
        adminJdbc().update("""
                INSERT INTO escalonamento_politica (tenant_id, tipo, status_atual, prioridade, degrau, horas_limite, papel_cobrado)
                VALUES (?, 'ADITIVO', ?, 'VIP', ?, ?, ?)
                """, tenant, STATUS, degrau, horas, papel);
    }

    private Alertas listarComo(UUID tenant) {
        return comoTenant(tenant, () -> alertas.listar());
    }

    @Test
    @DisplayName("cobranca emitida aparece no painel com a situacao de entrega pendente")
    void cobrancaAparecePendente() {
        Instant agora = Instant.now().truncatedTo(ChronoUnit.MICROS);
        politica(TENANT_A, 1, 24, "SECRETARIO");
        processoParado(TENANT_A, "2026/9001", agora.minus(25, ChronoUnit.HOURS));

        int emitidas = comoTenant(TENANT_A, () -> antiGaveta.varrer(agora));
        assertThat(emitidas).isEqualTo(1);

        Alertas a = listarComo(TENANT_A);
        assertThat(a.processosTravados()).isEqualTo(1);
        assertThat(a.cobrancas24h()).isEqualTo(1);
        assertThat(a.aguardandoEntrega()).isEqualTo(1);
        assertThat(a.itens()).hasSize(1);

        var item = a.itens().get(0);
        assertThat(item.numero()).isEqualTo("2026/9001");
        assertThat(item.papelCobrado()).isEqualTo("SECRETARIO");
        assertThat(item.degrau()).isEqualTo(1);
        assertThat(item.horasLimite()).isEqualTo(24);
        assertThat(item.situacaoEntrega()).isEqualTo("PENDENTE");
        assertThat(item.motivoErro()).isNull();
        assertThat(item.aindaNaMesa()).isTrue();
        assertThat(item.entregueEm()).isNull();
    }

    @Test
    @DisplayName("isolamento: outro municipio nao ve as cobrancas nem a contagem deste")
    void outroMunicipioNaoVe() {
        Instant agora = Instant.now().truncatedTo(ChronoUnit.MICROS);
        politica(TENANT_A, 1, 24, "SECRETARIO");
        processoParado(TENANT_A, "2026/9002", agora.minus(25, ChronoUnit.HOURS));
        comoTenant(TENANT_A, () -> antiGaveta.varrer(agora));

        Alertas b = listarComo(TENANT_B);
        assertThat(b.processosTravados()).isZero();
        assertThat(b.cobrancas24h()).isZero();
        assertThat(b.aguardandoEntrega()).isZero();
        assertThat(b.itens()).isEmpty();
    }

    @Test
    @DisplayName("situacao acompanha o outbox: entregue, com erro (texto legivel) ou pendente")
    void situacaoAcompanhaOOutbox() {
        Instant agora = Instant.now().truncatedTo(ChronoUnit.MICROS);
        politica(TENANT_A, 1, 24, "SECRETARIO");
        processoParado(TENANT_A, "2026/9003", agora.minus(25, ChronoUnit.HOURS));
        comoTenant(TENANT_A, () -> antiGaveta.varrer(agora));

        // o relay falhou por falta de destinatario: fica com erro e volta a tentar
        adminJdbc().update("UPDATE evento_outbox SET ultimo_erro = ?, tentativas = 1 WHERE tenant_id = ?",
                AntiGavetaRelay.ERRO_SEM_DESTINATARIO, TENANT_A);
        Alertas comErro = listarComo(TENANT_A);
        assertThat(comErro.itens().get(0).situacaoEntrega()).isEqualTo("COM_ERRO");
        assertThat(comErro.itens().get(0).motivoErro()).isEqualTo(AlertasAntiGavetaService.MOTIVO_SEM_DESTINATARIO);
        assertThat(comErro.aguardandoEntrega()).isEqualTo(1);

        // entregue: sai da fila e ganha a hora da entrega
        adminJdbc().update("UPDATE evento_outbox SET publicado_em = now(), ultimo_erro = NULL WHERE tenant_id = ?", TENANT_A);
        Alertas entregue = listarComo(TENANT_A);
        assertThat(entregue.itens().get(0).situacaoEntrega()).isEqualTo("ENTREGUE");
        assertThat(entregue.itens().get(0).entregueEm()).isNotNull();
        assertThat(entregue.aguardandoEntrega()).isZero();
    }

    @Test
    @DisplayName("passagem encerrada: o processo saiu da mesa e deixa de contar como travado")
    void passagemEncerradaNaoContaComoTravado() {
        Instant agora = Instant.now().truncatedTo(ChronoUnit.MICROS);
        politica(TENANT_A, 1, 24, "SECRETARIO");
        UUID id = processoParado(TENANT_A, "2026/9004", agora.minus(25, ChronoUnit.HOURS));
        comoTenant(TENANT_A, () -> antiGaveta.varrer(agora));

        // o processo ganhou nova passagem na mesa (entrou_na_mesa_em mudou): o disparo antigo continua no historico
        adminJdbc().update("UPDATE processo SET entrou_na_mesa_em = ? WHERE id = ?", Timestamp.from(agora), id);

        Alertas a = listarComo(TENANT_A);
        assertThat(a.processosTravados()).isZero();
        assertThat(a.itens()).hasSize(1);
        assertThat(a.itens().get(0).aindaNaMesa()).isFalse();
    }
}
