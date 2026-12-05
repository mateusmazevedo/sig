package br.com.aetos.sig.fiscal;

import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Carga de teste dos modulos fiscais, feita como o dono do esquema (a API nao escreve nestas tabelas). */
public final class FiscalTestDados {

    static final List<String> TABELAS = List.of("fiscal_receita_fonte", "fiscal_caixa_saldo", "fiscal_caixa_obrigacao",
            "fiscal_execucao_secretaria", "fiscal_minimo_constitucional", "fiscal_folha_secretaria", "fiscal_folha_vinculo");

    private FiscalTestDados() {}

    /** Cria (ou reaproveita) uma secretaria do municipio, como o dono do esquema, e devolve o id. */
    public static UUID secretaria(JdbcTemplate admin, UUID tenant, String codigo, String nome) {
        admin.update("INSERT INTO secretaria (tenant_id, codigo, nome) VALUES (?, ?, ?) ON CONFLICT DO NOTHING", tenant, codigo, nome);
        return admin.queryForObject("SELECT id FROM secretaria WHERE tenant_id = ? AND codigo = ?", UUID.class, tenant, codigo);
    }

    /** Uma linha em cada tabela; {@code marca} (arrecadado, saldo...) identifica de quem e o dado. */
    public static void semear(JdbcTemplate admin, UUID tenant, LocalDate comp, long marca) {
        BigDecimal v = BigDecimal.valueOf(marca);
        UUID educacao = secretaria(admin, tenant, "EDU", "Educacao");
        admin.update("""
                INSERT INTO fiscal_receita_fonte (tenant_id, competencia, fonte, previsao_anual, meta_mes, arrecadado_mes,
                                                  acumulado, acumulado_ano_anterior)
                VALUES (?, ?, 'ISS', ?, ?, ?, ?, ?)""", tenant, comp, v.multiply(BigDecimal.TEN), v, v, v.multiply(BigDecimal.TWO), v);
        admin.update("INSERT INTO fiscal_caixa_saldo (tenant_id, competencia, origem, vinculado, saldo) VALUES (?, ?, 'Livre', false, ?)",
                tenant, comp, v);
        admin.update("INSERT INTO fiscal_caixa_obrigacao (tenant_id, competencia, obrigacoes_a_pagar) VALUES (?, ?, ?)",
                tenant, comp, v);
        admin.update("""
                INSERT INTO fiscal_execucao_secretaria (tenant_id, competencia, secretaria_id, dotacao_atualizada, empenhado, liquidado, pago)
                VALUES (?, ?, ?, ?, ?, ?, ?)""", tenant, comp, educacao, v.multiply(BigDecimal.TEN), v.multiply(BigDecimal.TWO), v, v);
        admin.update("""
                INSERT INTO fiscal_minimo_constitucional (tenant_id, competencia, area, fundamento, minimo_pct, aplicado_pct)
                VALUES (?, ?, 'Ensino', 'CF, art. 212', 25, 27.4)""", tenant, comp);
        admin.update("""
                INSERT INTO fiscal_folha_secretaria (tenant_id, competencia, secretaria_id, servidores, bruto, encargos, liquido, bruto_mes_anterior)
                VALUES (?, ?, ?, ?, ?, 10, ?, ?)""", tenant, comp, educacao, (int) marca, v, v, v);
        admin.update("INSERT INTO fiscal_folha_vinculo (tenant_id, competencia, vinculo, servidores, bruto) VALUES (?, ?, 'Efetivos', ?, ?)",
                tenant, comp, (int) marca, v);
    }
}
