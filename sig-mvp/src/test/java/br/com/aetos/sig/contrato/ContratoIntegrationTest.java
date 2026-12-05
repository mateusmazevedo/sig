package br.com.aetos.sig.contrato;

import br.com.aetos.sig.IntegrationTestBase;
import br.com.aetos.sig.contrato.Contrato.Modalidade;
import br.com.aetos.sig.contrato.Contrato.TipoObjeto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContratoIntegrationTest extends IntegrationTestBase {

    @Autowired
    private ContratoRepository repo;

    @Autowired
    private JdbcTemplate jdbc;

    private record Saldo(BigDecimal acrescimo, BigDecimal valorAtual, LocalDate vigenciaFimAtual) {}

    // =====================================================================================
    // 1. ISOLAMENTO ENTRE TENANTS
    // =====================================================================================

    /** Tenant A (Rosario): contratos 001 e 002. Tenant B (Sao Luis): contrato 001 (mesmo numero). */
    private record Massa(UUID a001, UUID a002, UUID b001) {}

    private Massa semear() {
        UUID a001 = comoTenant(TENANT_A, () -> repo.saveAndFlush(
                contrato("001", "1000000.00", TipoObjeto.SERVICO_CONTINUO, "25.00")).getId());
        UUID a002 = comoTenant(TENANT_A, () -> repo.saveAndFlush(
                contrato("002", "500000.00", TipoObjeto.SERVICO_CONTINUO, "25.00")).getId());
        UUID b001 = comoTenant(TENANT_B, () -> repo.saveAndFlush(
                contrato("001", "2000000.00", TipoObjeto.SERVICO_CONTINUO, "25.00")).getId());
        return new Massa(a001, a002, b001);
    }

    @Test
    @DisplayName("Tenant A lista apenas os proprios contratos; o tenant_id e gravado pelo Hibernate")
    void tenantAListaSomenteSeusContratos() {
        semear();

        List<Contrato> doA = comoTenant(TENANT_A, () -> repo.findAll());

        assertThat(doA).hasSize(2);
        assertThat(doA).extracting(Contrato::getTenantId).containsOnly(TENANT_A);
        assertThat(doA).extracting(Contrato::getNumero).containsExactlyInAnyOrder("001", "002");
    }

    @Test
    @DisplayName("Tenant A nao encontra contrato do tenant B, nem por id nem por numero repetido")
    void tenantANaoVeContratoDoTenantB() {
        Massa m = semear();

        assertThat(comoTenant(TENANT_A, () -> repo.findById(m.b001()))).isEmpty();

        // o numero 001/2026 existe nos dois tenants: A recebe o seu, nunca o de B
        Contrato achado = comoTenant(TENANT_A, () -> repo.findByNumeroAndAno("001", (short) 2026)).orElseThrow();
        assertThat(achado.getId()).isEqualTo(m.a001());
        assertThat(achado.getTenantId()).isEqualTo(TENANT_A);
    }

    @Test
    @DisplayName("Tenant A nao consegue alterar contrato do tenant B (JPQL e SQL nativo)")
    void tenantANaoAlteraContratoDoTenantB() {
        Massa m = semear();

        int viaJpql = comoTenant(TENANT_A, () -> repo.atualizarObjeto(m.b001(), "ALTERADO PELO A"));
        int viaSqlNativo = comoTenant(TENANT_A, () ->
                jdbc.update("UPDATE contrato SET objeto = 'ALTERADO PELO A' WHERE id = ?", m.b001()));

        assertThat(viaJpql).isZero();
        assertThat(viaSqlNativo).isZero();
        Contrato doB = comoTenant(TENANT_B, () -> repo.findById(m.b001())).orElseThrow();
        assertThat(doB.getObjeto()).isEqualTo("Servicos de limpeza");
    }

    @Test
    @DisplayName("SQL nativo (que o @TenantId nao filtra) e contido pelo RLS no banco")
    void sqlNativoEContidoPeloRls() {
        Massa m = semear();

        Long total = comoTenant(TENANT_A, () -> jdbc.queryForObject("SELECT count(*) FROM contrato", Long.class));
        Long doB = comoTenant(TENANT_A, () ->
                jdbc.queryForObject("SELECT count(*) FROM contrato WHERE id = ?", Long.class, m.b001()));

        assertThat(total).isEqualTo(2L);   // sem o RLS seriam 3
        assertThat(doB).isZero();
        // o sig_app nao tem DELETE em contrato (V12): nem o proprio municipio apaga, muito menos o alheio
        assertThatThrownBy(() -> comoTenant(TENANT_A, () -> jdbc.update("DELETE FROM contrato WHERE id = ?", m.b001())))
                .hasStackTraceContaining("permission denied");
        assertThat(comoTenant(TENANT_B, () -> repo.findById(m.b001()))).isPresent();
    }

    @Test
    @DisplayName("Tenant A nao consegue inserir linha em nome do tenant B (WITH CHECK do RLS)")
    void tenantANaoInsereEmNomeDoTenantB() {
        semear();

        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> jdbc.update("""
                INSERT INTO contrato (tenant_id, numero, ano, modalidade, objeto, tipo_objeto, secretaria_codigo,
                    secretaria_nome, fornecedor_cnpj, fornecedor_razao_social, valor_inicial, valor_atual,
                    limite_acrescimo_pct, data_assinatura, vigencia_inicio, vigencia_fim_original, vigencia_fim_atual)
                VALUES (?, '999', 2026, 'PREGAO', 'forjado', 'COMPRA', 'S', 'S', '1', 'F', 100, 100, 25,
                    '2026-01-01', '2026-01-01', '2026-12-31', '2026-12-31')
                """, TENANT_B)))
                .isInstanceOf(DataAccessException.class)
                // o Spring mapeia o SQLSTATE 42501 (RLS) para BadSqlGrammar: a mensagem do motor esta na CAUSA
                .hasStackTraceContaining("row-level security");
    }

    @Test
    @DisplayName("Tenant A nao consegue vincular aditivo a contrato do tenant B")
    void tenantANaoCriaAditivoEmContratoDoTenantB() {
        Massa m = semear();

        // a barreira e o trigger fn_aditivo_aplicar (BEFORE INSERT), que confere o contrato no tenant do contexto
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () ->
                inserirAditivo(TENANT_A, m.b001(), 1, "ACRESCIMO", "VIGENTE", "1000.00", null)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("inexistente para este tenant");
    }

    @Test
    @DisplayName("Sem tenant no contexto, nenhuma linha e visivel (falha fechada)")
    void semTenantNaoEnxergaNada() {
        semear();

        assertThat(semTenant(() -> repo.findAll())).isEmpty();
        assertThat(semTenant(() -> jdbc.queryForObject("SELECT count(*) FROM contrato", Long.class))).isZero();
    }

    @Test
    @DisplayName("app.tenant_id vale so dentro da transacao e nao vaza pela conexao reutilizada do pool")
    void tenantNaoVazaEntreTransacoes() {
        String leitura = "SELECT NULLIF(current_setting('app.tenant_id', true), '')";

        String emA = comoTenant(TENANT_A, () -> jdbc.queryForObject(leitura, String.class));
        String semContexto = semTenant(() -> jdbc.queryForObject(leitura, String.class));
        String emB = comoTenant(TENANT_B, () -> jdbc.queryForObject(leitura, String.class));

        assertThat(emA).isEqualTo(TENANT_A.toString());
        assertThat(semContexto).isNull();   // pool de 1 conexao: seria "A" se vazasse
        assertThat(emB).isEqualTo(TENANT_B.toString());
    }

    // =====================================================================================
    // 2. TRIGGER DE ADITIVO (Lei 14.133/21, art. 125)
    // =====================================================================================

    @Test
    @DisplayName("Acrescimo dentro do limite e aplicado ao contrato")
    void acrescimoDentroDoLimiteAtualizaSaldo() {
        UUID id = novoContratoDoA("1000000.00", TipoObjeto.SERVICO_CONTINUO, "25.00");

        comoTenantVoid(TENANT_A, () -> inserirAditivo(TENANT_A, id, 1, "ACRESCIMO", "VIGENTE", "200000.00", null));

        Saldo s = saldo(id);
        assertThat(s.acrescimo()).isEqualByComparingTo("200000.00");
        assertThat(s.valorAtual()).isEqualByComparingTo("1200000.00");
    }

    @Test
    @DisplayName("Acrescimo que ultrapassa 25% falha, faz rollback e nao altera o contrato")
    void acrescimoAcimaDe25PorcentoFalha() {
        UUID id = novoContratoDoA("1000000.00", TipoObjeto.SERVICO_CONTINUO, "25.00");
        comoTenantVoid(TENANT_A, () -> inserirAditivo(TENANT_A, id, 1, "ACRESCIMO", "VIGENTE", "200000.00", null));

        // 200.000 + 60.000 = 260.000 > 250.000 (25% de 1.000.000)
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () ->
                inserirAditivo(TENANT_A, id, 2, "ACRESCIMO", "VIGENTE", "60000.00", null)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("limite de acrescimo");

        assertThat(saldo(id).acrescimo()).isEqualByComparingTo("200000.00");
        assertThat(contarAditivos(id)).isEqualTo(1L);   // o segundo nao ficou gravado
    }

    @Test
    @DisplayName("O limite exato (25,00%) e aceito; um centavo a mais e rejeitado")
    void limiteExatoEAceitoUmCentavoAMaisNao() {
        UUID id = novoContratoDoA("1000000.00", TipoObjeto.SERVICO_CONTINUO, "25.00");

        comoTenantVoid(TENANT_A, () -> inserirAditivo(TENANT_A, id, 1, "ACRESCIMO", "VIGENTE", "250000.00", null));
        assertThat(saldo(id).acrescimo()).isEqualByComparingTo("250000.00");

        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () ->
                inserirAditivo(TENANT_A, id, 2, "ACRESCIMO", "VIGENTE", "0.01", null)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(saldo(id).acrescimo()).isEqualByComparingTo("250000.00");
    }

    @Test
    @DisplayName("Aditivo em rascunho nao consome limite, mas a validacao ocorre quando vira VIGENTE")
    void rascunhoNaoConsomeLimiteMasValidaAoVigorar() {
        UUID id = novoContratoDoA("1000000.00", TipoObjeto.SERVICO_CONTINUO, "25.00");

        comoTenantVoid(TENANT_A, () -> inserirAditivo(TENANT_A, id, 1, "ACRESCIMO", "RASCUNHO", "300000.00", null));
        assertThat(saldo(id).acrescimo()).isEqualByComparingTo("0.00");

        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> jdbc.update(
                "UPDATE aditivo_contrato SET status = 'VIGENTE' WHERE contrato_id = ? AND numero_aditivo = 1", id)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("limite de acrescimo");
        assertThat(saldo(id).acrescimo()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("Reforma de edificio ou equipamento aceita ate 50%")
    void reformaAceitaAte50Porcento() {
        UUID id = novoContratoDoA("1000000.00", TipoObjeto.REFORMA_EDIFICIO_EQUIPAMENTO, "50.00");

        comoTenantVoid(TENANT_A, () -> inserirAditivo(TENANT_A, id, 1, "ACRESCIMO", "VIGENTE", "450000.00", null));

        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () ->
                inserirAditivo(TENANT_A, id, 2, "ACRESCIMO", "VIGENTE", "60000.00", null)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(saldo(id).acrescimo()).isEqualByComparingTo("450000.00");
    }

    @Test
    @DisplayName("Cancelar aditivo vigente devolve o saldo de acrescimo")
    void cancelarAditivoDevolveSaldo() {
        UUID id = novoContratoDoA("1000000.00", TipoObjeto.SERVICO_CONTINUO, "25.00");
        comoTenantVoid(TENANT_A, () -> inserirAditivo(TENANT_A, id, 1, "ACRESCIMO", "VIGENTE", "250000.00", null));

        comoTenantVoid(TENANT_A, () -> jdbc.update(
                "UPDATE aditivo_contrato SET status = 'CANCELADO' WHERE contrato_id = ? AND numero_aditivo = 1", id));

        Saldo s = saldo(id);
        assertThat(s.acrescimo()).isEqualByComparingTo("0.00");
        assertThat(s.valorAtual()).isEqualByComparingTo("1000000.00");
        // e o limite volta a estar disponivel
        comoTenantVoid(TENANT_A, () -> inserirAditivo(TENANT_A, id, 2, "ACRESCIMO", "VIGENTE", "250000.00", null));
        assertThat(saldo(id).acrescimo()).isEqualByComparingTo("250000.00");
    }

    @Test
    @DisplayName("Prorrogacao alem da vigencia maxima legal e rejeitada")
    void prorrogacaoAcimaDaVigenciaMaximaFalha() {
        UUID id = novoContratoDoA("1000000.00", TipoObjeto.SERVICO_CONTINUO, "25.00");   // maxima: 2031-01-31

        comoTenantVoid(TENANT_A, () -> inserirAditivo(TENANT_A, id, 1, "PRORROGACAO", "VIGENTE", "0",
                LocalDate.of(2028, 1, 31)));
        assertThat(saldo(id).vigenciaFimAtual()).isEqualTo(LocalDate.of(2028, 1, 31));

        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> inserirAditivo(TENANT_A, id, 2, "PRORROGACAO",
                "VIGENTE", "0", LocalDate.of(2031, 2, 1))))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("vigencia maxima legal");
        assertThat(saldo(id).vigenciaFimAtual()).isEqualTo(LocalDate.of(2028, 1, 31));
    }

    @Test
    @DisplayName("A constraint do contrato barra acrescimo acima do limite mesmo sem passar pela trigger")
    void constraintDoContratoProtegeContraAtualizacaoDireta() {
        UUID id = novoContratoDoA("1000000.00", TipoObjeto.SERVICO_CONTINUO, "25.00");

        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> jdbc.update(
                "UPDATE contrato SET acrescimo_acumulado = 300000.00 WHERE id = ?", id)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_contrato_limite_acr");
    }

    // =====================================================================================
    // Fixtures e utilitarios
    // =====================================================================================

    private UUID novoContratoDoA(String valorInicial, TipoObjeto tipo, String limitePct) {
        // numero curto: processo_numero e varchar(40) e recebe "PROC-" + numero
        return comoTenant(TENANT_A, () -> repo.saveAndFlush(contrato("T-" + UUID.randomUUID().toString().substring(0, 8),
                valorInicial, tipo, limitePct)).getId());
    }

    private Contrato contrato(String numero, String valorInicial, TipoObjeto tipo, String limitePct) {
        Contrato c = new Contrato();
        c.setNumero(numero.length() > 30 ? numero.substring(0, 30) : numero);
        c.setAno((short) 2026);
        c.setProcessoNumero("PROC-" + numero);
        c.setModalidade(Modalidade.PREGAO);
        c.setObjeto("Servicos de limpeza");
        c.setTipoObjeto(tipo);
        c.setMaoDeObraDedicada(true);
        c.setSecretariaCodigo("SEMAD");
        c.setSecretariaNome("Secretaria de Administracao");
        c.setFornecedorCnpj("11222333000181");
        c.setFornecedorRazaoSocial("Limpeza Modelo Ltda");
        c.setValorInicial(new BigDecimal(valorInicial));
        c.setLimiteAcrescimoPct(new BigDecimal(limitePct));
        c.setDataAssinatura(LocalDate.of(2026, 1, 10));
        c.setVigenciaInicio(LocalDate.of(2026, 2, 1));
        c.setVigenciaFimOriginal(LocalDate.of(2027, 1, 31));
        c.setVigenciaMaximaLegal(LocalDate.of(2031, 1, 31));
        return c;
    }

    private void inserirAditivo(UUID tenant, UUID contratoId, int numero, String tipo, String status,
                                String valor, LocalDate novaVigenciaFim) {
        jdbc.update("""
                INSERT INTO aditivo_contrato (tenant_id, contrato_id, numero_aditivo, tipo, status,
                    valor_variacao, nova_vigencia_fim, justificativa)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                new Object[]{tenant, contratoId, numero, tipo, status, new BigDecimal(valor), novaVigenciaFim, "teste"},
                new int[]{Types.OTHER, Types.OTHER, Types.SMALLINT, Types.VARCHAR, Types.VARCHAR,
                        Types.NUMERIC, Types.DATE, Types.VARCHAR});
    }

    private Saldo saldo(UUID contratoId) {
        return comoTenant(TENANT_A, () -> jdbc.queryForObject(
                "SELECT acrescimo_acumulado, valor_atual, vigencia_fim_atual FROM contrato WHERE id = ?",
                (rs, i) -> new Saldo(rs.getBigDecimal(1), rs.getBigDecimal(2), rs.getObject(3, LocalDate.class)),
                contratoId));
    }

    private Long contarAditivos(UUID contratoId) {
        return comoTenant(TENANT_A, () -> jdbc.queryForObject(
                "SELECT count(*) FROM aditivo_contrato WHERE contrato_id = ?", Long.class, contratoId));
    }
}
