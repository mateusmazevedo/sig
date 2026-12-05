package br.com.aetos.sig.assinatura;

import br.com.aetos.sig.shared.error.RegraNegocioException;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaCertStore;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.bouncycastle.cms.CMSSignedDataGenerator;
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoGeneratorBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pacotes PKCS#7 de verdade, gerados aqui com BouncyCastle: cadeia de teste (raiz + signatario) e truststore
 * PKCS#12 com a raiz como ancora. Cobre assinatura valida, adulterada e certificado invalido. A revogacao fica
 * desligada porque os certificados de teste nao publicam CRL; a producao mantem a verificacao ligada.
 */
class ValidadorCadeiaIcpBrasilTest {

    private static final String SENHA = "senha-de-teste";
    private static final String MODELO = "https://{subdominio}.sig.exemplo.gov.br/api/v1/assinatura/govbr/callback";
    private static final byte[] DOCUMENTO = "hash-do-documento-processo-2026-0123".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path diretorio;

    private static KeyPair chaves() throws Exception {
        KeyPairGenerator gerador = KeyPairGenerator.getInstance("RSA");
        gerador.initialize(2048);
        return gerador.generateKeyPair();
    }

    private static X509Certificate certificado(X500Name emissor, KeyPair emissorChaves, KeyPair sujeito,
                                               String cn, boolean ca, Date inicio, Date fim) throws Exception {
        X500Name nome = new X500Name("CN=" + cn);
        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                emissor, java.math.BigInteger.valueOf(System.nanoTime()), inicio, fim, nome, sujeito.getPublic());
        builder.addExtension(org.bouncycastle.asn1.x509.Extension.basicConstraints, true, new BasicConstraints(ca));
        builder.addExtension(org.bouncycastle.asn1.x509.Extension.keyUsage, true,
                new KeyUsage(ca ? KeyUsage.keyCertSign | KeyUsage.cRLSign : KeyUsage.digitalSignature));
        X509CertificateHolder holder = builder.build(
                new JcaContentSignerBuilder("SHA256withRSA").build(emissorChaves.getPrivate()));
        return new JcaX509CertificateConverter().getCertificate(holder);
    }

    private static Date daquiA(long dias) {
        return Date.from(Instant.now().plus(Duration.ofDays(dias)));
    }

    /** Assinatura destacada (o conteudo nao vai no pacote), como no lote de assinatura. */
    private static byte[] assinar(byte[] conteudo, PrivateKey chavePrivada, X509Certificate certificado,
                                  X509Certificate... extras) throws Exception {
        CMSSignedDataGenerator gerador = new CMSSignedDataGenerator();
        gerador.addSignerInfoGenerator(new JcaSimpleSignerInfoGeneratorBuilder()
                .build("SHA256withRSA", chavePrivada, certificado));
        List<X509Certificate> certs = new java.util.ArrayList<>();
        certs.add(certificado);
        certs.addAll(List.of(extras));
        gerador.addCertificates(new JcaCertStore(certs));
        return gerador.generate(new CMSProcessableByteArray(conteudo), false).getEncoded();
    }

    private Path truststore(X509Certificate... ancoras) throws Exception {
        KeyStore armazem = KeyStore.getInstance("PKCS12");
        armazem.load(null, null);
        for (int i = 0; i < ancoras.length; i++) {
            armazem.setCertificateEntry("ancora-" + i, ancoras[i]);
        }
        Path arquivo = diretorio.resolve("icp-" + System.nanoTime() + ".p12");
        try (OutputStream saida = Files.newOutputStream(arquivo)) {
            armazem.store(saida, SENHA.toCharArray());
        }
        return arquivo;
    }

    private ValidadorCadeiaIcpBrasil validador(Path truststore) {
        GovBrProperties props = new GovBrProperties(true, "c", "s", "https://a.gov.br/a", "https://a.gov.br/t", "",
                MODELO, truststore.toString(), SENHA, null);
        return new ValidadorCadeiaIcpBrasil(props, false);
    }

    private static void esperarCodigo(org.assertj.core.api.ThrowableAssert.ThrowingCallable acao, String codigo) {
        assertThatThrownBy(acao)
                .isInstanceOfSatisfying(RegraNegocioException.class,
                        e -> org.assertj.core.api.Assertions.assertThat(e.getCodigo()).isEqualTo(codigo));
    }

    @Test
    void assinaturaValidaComCadeiaConfiavelPassa() throws Exception {
        KeyPair raizChaves = chaves();
        X509Certificate raiz = certificado(new X500Name("CN=AC Teste Raiz"), raizChaves, raizChaves,
                "AC Teste Raiz", true, daquiA(-30), daquiA(3650));
        KeyPair folhaChaves = chaves();
        X509Certificate folha = certificado(new X500Name("CN=AC Teste Raiz"), raizChaves, folhaChaves,
                "Signatario Teste", false, daquiA(-10), daquiA(365));

        byte[] pacote = assinar(DOCUMENTO, folhaChaves.getPrivate(), folha, raiz);
        ValidadorCadeiaIcpBrasil validador = validador(truststore(raiz));

        assertThatCode(() -> validador.validar(pacote, DOCUMENTO)).doesNotThrowAnyException();
    }

    @Test
    void conteudoAdulteradoEhRecusado() throws Exception {
        KeyPair raizChaves = chaves();
        X509Certificate raiz = certificado(new X500Name("CN=AC Teste Raiz"), raizChaves, raizChaves,
                "AC Teste Raiz", true, daquiA(-30), daquiA(3650));
        KeyPair folhaChaves = chaves();
        X509Certificate folha = certificado(new X500Name("CN=AC Teste Raiz"), raizChaves, folhaChaves,
                "Signatario Teste", false, daquiA(-10), daquiA(365));

        byte[] pacote = assinar(DOCUMENTO, folhaChaves.getPrivate(), folha, raiz);
        ValidadorCadeiaIcpBrasil validador = validador(truststore(raiz));
        byte[] alterado = "hash-do-documento-processo-9999".getBytes(StandardCharsets.UTF_8);

        esperarCodigo(() -> validador.validar(pacote, alterado), "ASSINATURA_INVALIDA");
    }

    @Test
    void assinaturaDeOutraChaveComCertificadoDoSignatarioEhRecusada() throws Exception {
        KeyPair raizChaves = chaves();
        X509Certificate raiz = certificado(new X500Name("CN=AC Teste Raiz"), raizChaves, raizChaves,
                "AC Teste Raiz", true, daquiA(-30), daquiA(3650));
        KeyPair folhaChaves = chaves();
        X509Certificate folha = certificado(new X500Name("CN=AC Teste Raiz"), raizChaves, folhaChaves,
                "Signatario Teste", false, daquiA(-10), daquiA(365));

        // o pacote diz ser do signatario, mas foi assinado por outra chave (assinatura adulterada)
        KeyPair impostorChaves = chaves();
        byte[] pacote = assinar(DOCUMENTO, impostorChaves.getPrivate(), folha, raiz);
        ValidadorCadeiaIcpBrasil validador = validador(truststore(raiz));

        esperarCodigo(() -> validador.validar(pacote, DOCUMENTO), "ASSINATURA_INVALIDA");
    }

    @Test
    void certificadoDeCadeiaFormadaPorRaizDesconhecidaEhRecusado() throws Exception {
        KeyPair raizConfiavel = chaves();
        X509Certificate confiavel = certificado(new X500Name("CN=AC Confiavel"), raizConfiavel, raizConfiavel,
                "AC Confiavel", true, daquiA(-30), daquiA(3650));

        KeyPair raizEstranha = chaves();
        X509Certificate estranha = certificado(new X500Name("CN=AC Estranha"), raizEstranha, raizEstranha,
                "AC Estranha", true, daquiA(-30), daquiA(3650));
        KeyPair folhaChaves = chaves();
        X509Certificate folha = certificado(new X500Name("CN=AC Estranha"), raizEstranha, folhaChaves,
                "Signatario Teste", false, daquiA(-10), daquiA(365));

        byte[] pacote = assinar(DOCUMENTO, folhaChaves.getPrivate(), folha, estranha);
        ValidadorCadeiaIcpBrasil validador = validador(truststore(confiavel));

        esperarCodigo(() -> validador.validar(pacote, DOCUMENTO), "CADEIA_ICP_INVALIDA");
    }

    @Test
    void certificadoVencidoEhRecusado() throws Exception {
        KeyPair raizChaves = chaves();
        X509Certificate raiz = certificado(new X500Name("CN=AC Teste Raiz"), raizChaves, raizChaves,
                "AC Teste Raiz", true, daquiA(-30), daquiA(3650));
        KeyPair folhaChaves = chaves();
        X509Certificate vencido = certificado(new X500Name("CN=AC Teste Raiz"), raizChaves, folhaChaves,
                "Signatario Vencido", false, daquiA(-800), daquiA(-30));

        byte[] pacote = assinar(DOCUMENTO, folhaChaves.getPrivate(), vencido, raiz);
        ValidadorCadeiaIcpBrasil validador = validador(truststore(raiz));

        esperarCodigo(() -> validador.validar(pacote, DOCUMENTO), "CADEIA_ICP_INVALIDA");
    }

    @Test
    void pacoteSemCertificadoDoSignatarioEhRecusado() throws Exception {
        KeyPair raizChaves = chaves();
        X509Certificate raiz = certificado(new X500Name("CN=AC Teste Raiz"), raizChaves, raizChaves,
                "AC Teste Raiz", true, daquiA(-30), daquiA(3650));
        KeyPair folhaChaves = chaves();
        X509Certificate folha = certificado(new X500Name("CN=AC Teste Raiz"), raizChaves, folhaChaves,
                "Signatario Teste", false, daquiA(-10), daquiA(365));

        // a assinatura usa o certificado da folha, mas o pacote nao o inclui
        CMSSignedDataGenerator gerador = new CMSSignedDataGenerator();
        gerador.addSignerInfoGenerator(new JcaSimpleSignerInfoGeneratorBuilder()
                .build("SHA256withRSA", folhaChaves.getPrivate(), folha));
        byte[] pacote = gerador.generate(new CMSProcessableByteArray(DOCUMENTO), false).getEncoded();
        ValidadorCadeiaIcpBrasil validador = validador(truststore(raiz));

        esperarCodigo(() -> validador.validar(pacote, DOCUMENTO), "PKCS7_SEM_CERTIFICADO_DO_SIGNATARIO");
    }
}
