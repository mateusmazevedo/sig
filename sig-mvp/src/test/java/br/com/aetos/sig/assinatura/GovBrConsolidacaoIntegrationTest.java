package br.com.aetos.sig.assinatura;

import br.com.aetos.sig.IntegrationTestBase;
import br.com.aetos.sig.processo.Processo;
import br.com.aetos.sig.processo.ProcessoService;
import com.jayway.jsonpath.JsonPath;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.jcajce.JcaCertStore;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.bouncycastle.cms.CMSSignedDataGenerator;
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoGeneratorBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Assinatura ICP-Brasil de ponta a ponta SEM chaves reais: o OAuth e a API de assinatura do Gov.br sao simulados
 * (200 OK com PKCS#7 de verdade, gerado aqui com BouncyCastle: raiz + signatario de teste), e o validador usa um
 * truststore PKCS#12 com a raiz de teste como ancora. Tudo o mais e o codigo real: state amarrado ao lote,
 * autorizacao do lote, validacao do pacote, ASSINADO, tramitacao do processo, auditoria e RLS.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class GovBrConsolidacaoIntegrationTest extends IntegrationTestBase {

    private static final String SENHA = "senha-de-teste";
    private static final KeyPair RAIZ;
    private static final KeyPair FOLHA;
    private static final X509Certificate CERT_RAIZ;
    private static final X509Certificate CERT_FOLHA;
    private static final Path TRUSTSTORE;

    static {
        try {
            RAIZ = chaves();
            FOLHA = chaves();
            CERT_RAIZ = certificado(new X500Name("CN=AC Teste Raiz"), RAIZ, RAIZ, "AC Teste Raiz", true);
            CERT_FOLHA = certificado(new X500Name("CN=AC Teste Raiz"), RAIZ, FOLHA, "Prefeito de Teste:11122233344", false);
            KeyStore ks = KeyStore.getInstance("PKCS12");
            ks.load(null, null);
            ks.setCertificateEntry("raiz", CERT_RAIZ);
            TRUSTSTORE = Files.createTempFile("icp-teste", ".p12");
            try (OutputStream o = Files.newOutputStream(TRUSTSTORE)) {
                ks.store(o, SENHA.toCharArray());
            }
            TRUSTSTORE.toFile().deleteOnExit();
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void govbr(DynamicPropertyRegistry r) {
        r.add("sig.govbr.ativo", () -> "true");
        r.add("sig.govbr.client-id", () -> "cliente-teste");
        r.add("sig.govbr.client-secret", () -> "segredo-de-teste-bem-longo-0123456789");
        r.add("sig.govbr.url-autorizacao", () -> "https://sso.staging.acesso.gov.br/authorize");
        r.add("sig.govbr.url-token", () -> "https://sso.staging.acesso.gov.br/token");
        r.add("sig.govbr.url-assinatura", () -> "https://assinatura-api.staging.iti.br/lote");
        r.add("sig.govbr.redirect-uri-modelo", () -> "https://{subdominio}.sig.test/govbr/callback");
        r.add("sig.govbr.truststore", TRUSTSTORE::toString);
        r.add("sig.govbr.truststore-senha", () -> SENHA);
    }

    // ----------------------------------------------------------------- Gov.br simulado

    /** Comportamento da API do Governo simulada, mudado por teste. */
    static final Set<String> ADULTERAR = ConcurrentHashMap.newKeySet();   // processos cujo pacote assina OUTRO conteudo
    static final Set<String> OMITIR = ConcurrentHashMap.newKeySet();      // processos que o Governo nao devolve
    static volatile boolean governoForaDoAr;
    static volatile int chamadasEnviarLote;

    @TestConfiguration
    static class GovernoSimulado {
        @Bean
        @Primary
        GovBrOAuthClient oauthSimulado() {
            return new GovBrOAuthClient() {
                @Override
                public String urlAutorizacao(String subdominio, String estado) {
                    return "https://sso.staging.acesso.gov.br/authorize?redirect_uri=https://" + subdominio + ".sig.test/govbr/callback&state=" + estado;
                }

                @Override
                public TokenGovBr trocarCodigo(String subdominio, String codigo) {
                    if (!"code-valido".equals(codigo)) throw new GovBrFalhaException("O Gov.br recusou o codigo de autorizacao");
                    return new TokenGovBr("token-de-teste", Instant.now().plusSeconds(60));
                }
            };
        }

        @Bean
        @Primary
        GovBrAssinaturaClient assinaturaSimulada() {
            return (subdominio, loteId, itens, token) -> {
                chamadasEnviarLote++;
                if (governoForaDoAr) throw new GovBrFalhaException("O Gov.br nao aceitou o envio do lote (HTTP 503)");
                assertThat(token).isEqualTo("token-de-teste");
                List<GovBrAssinaturaClient.ItemAssinado> saida = new java.util.ArrayList<>();
                for (GovBrAssinaturaClient.ItemEnvio i : itens) {
                    if (OMITIR.contains(i.referencia())) continue;
                    byte[] conteudo = HexFormat.of().parseHex(i.hashDocumento());
                    if (ADULTERAR.contains(i.referencia())) conteudo = "outro documento".getBytes();
                    saida.add(new GovBrAssinaturaClient.ItemAssinado(i.referencia(), pkcs7(conteudo)));
                }
                return new GovBrAssinaturaClient.ResultadoLote("govbr-" + loteId, saida);
            };
        }

        /** Revogacao desligada: certificados de teste nao publicam CRL (a producao mantem ligada). */
        @Bean
        @Primary
        ValidadorCadeiaIcpBrasil validadorDeTeste(GovBrProperties props) {
            return new ValidadorCadeiaIcpBrasil(props, false);
        }
    }

    private static byte[] pkcs7(byte[] conteudo) {
        try {
            CMSSignedDataGenerator g = new CMSSignedDataGenerator();
            g.addSignerInfoGenerator(new JcaSimpleSignerInfoGeneratorBuilder().build("SHA256withRSA", FOLHA.getPrivate(), CERT_FOLHA));
            g.addCertificates(new JcaCertStore(List.of(CERT_FOLHA, CERT_RAIZ)));
            return g.generate(new CMSProcessableByteArray(conteudo), false).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static KeyPair chaves() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        return g.generateKeyPair();
    }

    private static X509Certificate certificado(X500Name emissor, KeyPair emissorChaves, KeyPair sujeito, String cn, boolean ca) throws Exception {
        JcaX509v3CertificateBuilder b = new JcaX509v3CertificateBuilder(emissor, java.math.BigInteger.valueOf(System.nanoTime()),
                Date.from(Instant.now().minus(Duration.ofDays(30))), Date.from(Instant.now().plus(Duration.ofDays(3650))),
                new X500Name("CN=" + cn), sujeito.getPublic());
        b.addExtension(org.bouncycastle.asn1.x509.Extension.basicConstraints, true, new BasicConstraints(ca));
        b.addExtension(org.bouncycastle.asn1.x509.Extension.keyUsage, true,
                new KeyUsage(ca ? KeyUsage.keyCertSign | KeyUsage.cRLSign : KeyUsage.digitalSignature));
        return new JcaX509CertificateConverter().getCertificate(b.build(new JcaContentSignerBuilder("SHA256withRSA").build(emissorChaves.getPrivate())));
    }

    // ----------------------------------------------------------------- apoio

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ProcessoService processos;

    @BeforeEach
    void limparSimulacao() {
        ADULTERAR.clear();
        OMITIR.clear();
        governoForaDoAr = false;
        chamadasEnviarLote = 0;
    }

    private static RequestPostProcessor token(UUID tenant, UUID usuario, String... papeis) {
        return jwt().jwt(j -> j.subject(usuario.toString()).claim("email", "prefeito@teste.gov.br")
                        .claim("roles", List.of(papeis)).claim("tenant_id", tenant.toString()))
                .authorities(AuthorityUtils.createAuthorityList(Arrays.stream(papeis).map(p -> "ROLE_" + p).toArray(String[]::new)));
    }

    private UUID naFila(UUID tenant, String numero) {
        UUID id = comoTenant(tenant, () -> processos.abrir(numero, "ADITIVO", "Aditivo " + numero, Processo.Prioridade.NORMAL,
                "AGUARDANDO_ASSINATURA", "GABINETE").getId());
        adminJdbc().update("UPDATE processo SET hash_documento = ? WHERE id = ?", sha(numero), id);
        return id;
    }

    private static String sha(String semente) {
        try {
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(semente.getBytes()));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private UUID criarLote(UUID tenant, UUID prefeito, UUID... processosIds) throws Exception {
        String ids = String.join(",", Arrays.stream(processosIds).map(i -> "\"" + i + "\"").toList());
        mvc.perform(post("/api/v1/lotes-assinatura").contentType(MediaType.APPLICATION_JSON).content("{\"processoIds\":[" + ids + "]}")
                .with(token(tenant, prefeito, "PREFEITO"))).andExpect(status().isCreated());
        return adminJdbc().queryForObject("SELECT id FROM assinatura_lote WHERE tenant_id = ? ORDER BY criado_em DESC LIMIT 1", UUID.class, tenant);
    }

    private String estadoDe(UUID tenant, UUID prefeito, UUID lote) throws Exception {
        String corpo = mvc.perform(post("/api/v1/assinatura/govbr/autorizacao").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loteId\":\"" + lote + "\"}").with(token(tenant, prefeito, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authorization_uri").value(startsWith("https://sso.staging.acesso.gov.br/authorize?")))
                .andReturn().getResponse().getContentAsString();
        String uri = JsonPath.read(corpo, "$.authorization_uri");
        return UriComponentsBuilder.fromUriString(uri).build().getQueryParams().getFirst("state");
    }

    private static String consolidarCorpo(String code, String state) {
        return "{\"code\":\"" + code + "\",\"state\":\"" + state + "\"}";
    }

    private String estadoProcesso(UUID id) {
        return adminJdbc().queryForObject("SELECT status_atual FROM processo WHERE id = ?", String.class, id);
    }

    private String estadoItem(UUID lote, UUID processo) {
        return adminJdbc().queryForObject("SELECT estado FROM assinatura WHERE lote_id = ? AND processo_id = ?", String.class, lote, processo);
    }

    private List<Map<String, Object>> eventos(UUID processo) {
        return adminJdbc().queryForList("SELECT acao, detalhe FROM auditoria_log WHERE entidade_id = ? ORDER BY data_hora, id", processo);
    }

    // ----------------------------------------------------------------- testes

    @Test
    @DisplayName("caminho feliz: PKCS#7 valido -> item ASSINADO, processo ASSINADO, lote CONCLUIDO e a pena na auditoria e na timeline")
    void assinaDeVerdade() throws Exception {
        UUID prefeito = criarUsuario(TENANT_A, "prefeito@a.gov.br", "senha-forte-1", null, "PREFEITO");
        UUID p = naFila(TENANT_A, "2026/0200");
        UUID lote = criarLote(TENANT_A, prefeito, p);
        String state = estadoDe(TENANT_A, prefeito, lote);

        mvc.perform(post("/api/v1/assinatura/govbr/consolidar").contentType(MediaType.APPLICATION_JSON)
                        .content(consolidarCorpo("code-valido", state)).with(token(TENANT_A, prefeito, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CONCLUIDO"))
                .andExpect(jsonPath("$.itens[0].estado").value("ASSINADO"));

        assertThat(chamadasEnviarLote).isEqualTo(1);
        assertThat(estadoItem(lote, p)).isEqualTo("ASSINADO");
        assertThat(estadoProcesso(p)).isEqualTo("ASSINADO");
        assertThat(adminJdbc().queryForObject("SELECT octet_length(pacote_pkcs7) > 100 AND assinado_em IS NOT NULL FROM assinatura WHERE lote_id = ?", Boolean.class, lote)).isTrue();
        assertThat(adminJdbc().queryForObject("SELECT estado FROM assinatura_lote WHERE id = ?", String.class, lote)).isEqualTo("CONCLUIDO");
        assertThat(adminJdbc().queryForObject("SELECT concluido_em IS NOT NULL FROM assinatura_lote WHERE id = ?", Boolean.class, lote)).isTrue();

        var acoes = eventos(p).stream().map(e -> (String) e.get("acao")).toList();
        assertThat(acoes).contains("ASSINATURA_ICP_BRASIL", "DESPACHO");
        var icp = eventos(p).stream().filter(e -> "ASSINATURA_ICP_BRASIL".equals(e.get("acao"))).findFirst().orElseThrow();
        assertThat((String) icp.get("detalhe")).contains("ICP-Brasil").contains("Prefeito de Teste").contains(sha("2026/0200")).contains("govbr-" + lote);

        // a pena aparece na timeline do processo
        mvc.perform(get("/api/v1/processos/{id}/auditoria", p).with(token(TENANT_A, prefeito, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.acao=='ASSINATURA_ICP_BRASIL')].categoria").value("ASSINATURA"))
                .andExpect(jsonPath("$[?(@.acao=='ASSINATURA_ICP_BRASIL')].descricao").value("Assinado com certificado ICP-Brasil"));

        // o state nao serve de novo: o lote nao aguarda mais
        mvc.perform(post("/api/v1/assinatura/govbr/consolidar").contentType(MediaType.APPLICATION_JSON)
                        .content(consolidarCorpo("code-valido", state)).with(token(TENANT_A, prefeito, "PREFEITO")))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.codigo").value("LOTE_NAO_AGUARDA_AUTORIZACAO"));
        assertThat(chamadasEnviarLote).isEqualTo(1);
    }

    @Test
    @DisplayName("pacote que NAO confere com o hash do documento e recusado: FALHA, processo segue na fila, nada de ICP na auditoria")
    void pacoteAdulterado() throws Exception {
        UUID prefeito = criarUsuario(TENANT_A, "prefeito@a.gov.br", "senha-forte-1", null, "PREFEITO");
        UUID p = naFila(TENANT_A, "2026/0201");
        UUID lote = criarLote(TENANT_A, prefeito, p);
        String state = estadoDe(TENANT_A, prefeito, lote);
        ADULTERAR.add(p.toString());

        mvc.perform(post("/api/v1/assinatura/govbr/consolidar").contentType(MediaType.APPLICATION_JSON)
                        .content(consolidarCorpo("code-valido", state)).with(token(TENANT_A, prefeito, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CONCLUIDO_COM_FALHAS"))
                .andExpect(jsonPath("$.itens[0].estado").value("FALHA"))
                .andExpect(jsonPath("$.itens[0].motivo").value("ASSINATURA_INVALIDA"));

        assertThat(estadoProcesso(p)).isEqualTo("AGUARDANDO_ASSINATURA");
        assertThat(adminJdbc().queryForObject("SELECT pacote_pkcs7 IS NULL FROM assinatura WHERE lote_id = ?", Boolean.class, lote)).isTrue();
        var acoes = eventos(p).stream().map(e -> (String) e.get("acao")).toList();
        assertThat(acoes).contains("ASSINATURA_FALHOU").doesNotContain("ASSINATURA_ICP_BRASIL");
    }

    @Test
    @DisplayName("lote misto: um pacote bom assina, o ruim e o que o Governo nao devolveu falham, cada um no seu")
    void loteMisto() throws Exception {
        UUID prefeito = criarUsuario(TENANT_A, "prefeito@a.gov.br", "senha-forte-1", null, "PREFEITO");
        UUID bom = naFila(TENANT_A, "2026/0210");
        UUID ruim = naFila(TENANT_A, "2026/0211");
        UUID sumido = naFila(TENANT_A, "2026/0212");
        UUID lote = criarLote(TENANT_A, prefeito, bom, ruim, sumido);
        String state = estadoDe(TENANT_A, prefeito, lote);
        ADULTERAR.add(ruim.toString());
        OMITIR.add(sumido.toString());

        mvc.perform(post("/api/v1/assinatura/govbr/consolidar").contentType(MediaType.APPLICATION_JSON)
                        .content(consolidarCorpo("code-valido", state)).with(token(TENANT_A, prefeito, "PREFEITO")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("CONCLUIDO_COM_FALHAS"));

        assertThat(estadoItem(lote, bom)).isEqualTo("ASSINADO");
        assertThat(estadoItem(lote, ruim)).isEqualTo("FALHA");
        assertThat(estadoItem(lote, sumido)).isEqualTo("FALHA");
        assertThat(adminJdbc().queryForObject("SELECT motivo FROM assinatura WHERE lote_id = ? AND processo_id = ?", String.class, lote, sumido)).isEqualTo("SEM_PACOTE");
        assertThat(estadoProcesso(bom)).isEqualTo("ASSINADO");
        assertThat(estadoProcesso(ruim)).isEqualTo("AGUARDANDO_ASSINATURA");
        assertThat(estadoProcesso(sumido)).isEqualTo("AGUARDANDO_ASSINATURA");
    }

    @Test
    @DisplayName("Governo fora do ar no envio: 502, itens em FALHA (GOVBR_FALHA_ENVIO), lote encerrado e o processo continua na fila")
    void governoForaDoAr() throws Exception {
        UUID prefeito = criarUsuario(TENANT_A, "prefeito@a.gov.br", "senha-forte-1", null, "PREFEITO");
        UUID p = naFila(TENANT_A, "2026/0220");
        UUID lote = criarLote(TENANT_A, prefeito, p);
        String state = estadoDe(TENANT_A, prefeito, lote);
        governoForaDoAr = true;

        mvc.perform(post("/api/v1/assinatura/govbr/consolidar").contentType(MediaType.APPLICATION_JSON)
                        .content(consolidarCorpo("code-valido", state)).with(token(TENANT_A, prefeito, "PREFEITO")))
                .andExpect(status().isBadGateway()).andExpect(jsonPath("$.codigo").value("GOVBR_FALHA"));

        assertThat(estadoItem(lote, p)).isEqualTo("FALHA");
        assertThat(adminJdbc().queryForObject("SELECT motivo FROM assinatura WHERE lote_id = ?", String.class, lote)).isEqualTo("GOVBR_FALHA_ENVIO");
        assertThat(adminJdbc().queryForObject("SELECT estado FROM assinatura_lote WHERE id = ?", String.class, lote)).isEqualTo("CONCLUIDO_COM_FALHAS");
        assertThat(estadoProcesso(p)).isEqualTo("AGUARDANDO_ASSINATURA");
        assertThat(eventos(p).stream().map(e -> (String) e.get("acao")).toList()).contains("ASSINATURA_FALHOU");

        // a vaga ficou livre: um novo lote para o mesmo processo e aceito e, com o Governo de volta, assina
        governoForaDoAr = false;
        UUID lote2 = criarLote(TENANT_A, prefeito, p);
        mvc.perform(post("/api/v1/assinatura/govbr/consolidar").contentType(MediaType.APPLICATION_JSON)
                        .content(consolidarCorpo("code-valido", estadoDe(TENANT_A, prefeito, lote2))).with(token(TENANT_A, prefeito, "PREFEITO")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("CONCLUIDO"));
        assertThat(estadoProcesso(p)).isEqualTo("ASSINADO");
    }

    @Test
    @DisplayName("code recusado pelo Gov.br: 502 e NADA muda (lote segue aguardando, processo intacto)")
    void codeRecusado() throws Exception {
        UUID prefeito = criarUsuario(TENANT_A, "prefeito@a.gov.br", "senha-forte-1", null, "PREFEITO");
        UUID p = naFila(TENANT_A, "2026/0230");
        UUID lote = criarLote(TENANT_A, prefeito, p);
        String state = estadoDe(TENANT_A, prefeito, lote);

        mvc.perform(post("/api/v1/assinatura/govbr/consolidar").contentType(MediaType.APPLICATION_JSON)
                        .content(consolidarCorpo("code-errado", state)).with(token(TENANT_A, prefeito, "PREFEITO")))
                .andExpect(status().isBadGateway());
        assertThat(adminJdbc().queryForObject("SELECT estado FROM assinatura_lote WHERE id = ?", String.class, lote)).isEqualTo("AGUARDANDO_AUTORIZACAO");
        assertThat(estadoItem(lote, p)).isEqualTo("PENDENTE");
        assertThat(chamadasEnviarLote).isZero();
    }

    @Test
    @DisplayName("state: forjado, sem lote, de outro municipio ou de outro prefeito = 403; nunca chega ao Gov.br")
    void stateNaoConfiavel() throws Exception {
        UUID prefeito = criarUsuario(TENANT_A, "prefeito@a.gov.br", "senha-forte-1", null, "PREFEITO");
        UUID outro = criarUsuario(TENANT_A, "outro@a.gov.br", "senha-forte-1", null, "PREFEITO");
        UUID prefeitoB = criarUsuario(TENANT_B, "prefeito@b.gov.br", "senha-forte-1", null, "PREFEITO");
        UUID p = naFila(TENANT_A, "2026/0240");
        UUID lote = criarLote(TENANT_A, prefeito, p);
        String state = estadoDe(TENANT_A, prefeito, lote);
        var json = MediaType.APPLICATION_JSON;

        mvc.perform(post("/api/v1/assinatura/govbr/consolidar").contentType(json).content(consolidarCorpo("code-valido", state + "x"))
                .with(token(TENANT_A, prefeito, "PREFEITO"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/assinatura/govbr/consolidar").contentType(json).content(consolidarCorpo("code-valido", state))
                .with(token(TENANT_B, prefeitoB, "PREFEITO"))).andExpect(status().isForbidden());                 // municipio do state != do token
        mvc.perform(post("/api/v1/assinatura/govbr/consolidar").contentType(json).content(consolidarCorpo("code-valido", state))
                .with(token(TENANT_A, outro, "PREFEITO"))).andExpect(status().isForbidden());                     // lote de outro prefeito
        String semLote = new GovBrEstadoOAuthAcesso().semLote();
        mvc.perform(post("/api/v1/assinatura/govbr/consolidar").contentType(json).content(consolidarCorpo("code-valido", semLote))
                .with(token(TENANT_A, prefeito, "PREFEITO"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/assinatura/govbr/consolidar").contentType(json).content(consolidarCorpo("code-valido", state))
                .with(token(TENANT_A, prefeito, "FISCAL"))).andExpect(status().isForbidden());                    // papel
        mvc.perform(post("/api/v1/assinatura/govbr/consolidar").contentType(json).content(consolidarCorpo("code-valido", state))).andExpect(status().isUnauthorized());

        assertThat(chamadasEnviarLote).isZero();
        assertThat(estadoItem(lote, p)).isEqualTo("PENDENTE");
        assertThat(estadoProcesso(p)).isEqualTo("AGUARDANDO_ASSINATURA");
    }

    @Test
    @DisplayName("isolamento: outro municipio nao inicia o fluxo do lote de A (404) e o status informa o Gov.br pronto")
    void isolamentoEStatus() throws Exception {
        UUID prefeito = criarUsuario(TENANT_A, "prefeito@a.gov.br", "senha-forte-1", null, "PREFEITO");
        UUID prefeitoB = criarUsuario(TENANT_B, "prefeito@b.gov.br", "senha-forte-1", null, "PREFEITO");
        UUID lote = criarLote(TENANT_A, prefeito, naFila(TENANT_A, "2026/0250"));

        mvc.perform(post("/api/v1/assinatura/govbr/autorizacao").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loteId\":\"" + lote + "\"}").with(token(TENANT_B, prefeitoB, "PREFEITO")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/assinatura/govbr/status").with(token(TENANT_A, prefeito, "PREFEITO")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.disponivel").value(true));
        mvc.perform(get("/api/v1/assinatura/govbr/status").with(token(TENANT_A, prefeito, "FISCAL"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/assinatura/govbr/autorizacao").contentType(MediaType.APPLICATION_JSON).content("{}")
                .with(token(TENANT_A, prefeito, "PREFEITO"))).andExpect(status().isBadRequest());
    }

    /** State valido mas SEM lote (o formato antigo), assinado com o mesmo segredo do app. */
    @org.springframework.stereotype.Component
    static class GovBrEstadoOAuthAcesso {
        String semLote() {
            return holder.gerar("rosario");
        }
    }

    @Autowired
    void injetar(GovBrEstadoOAuth e) {
        holder = e;
    }

    static GovBrEstadoOAuth holder;
}
