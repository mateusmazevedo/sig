package br.com.aetos.sig.assinatura;

import br.com.aetos.sig.shared.error.RegraNegocioException;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cms.CMSException;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.cms.CMSVerifierCertificateNotValidException;
import org.bouncycastle.cms.SignerInformation;
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.util.Store;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertPath;
import java.security.cert.CertPathValidator;
import java.security.cert.CertificateFactory;
import java.security.cert.PKIXParameters;
import java.security.cert.TrustAnchor;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Verifica o pacote PKCS#7 (CMS) de assinatura devolvido pelo Gov.br, em duas etapas, ambas obrigatorias:
 *
 *  1. ASSINATURA: a assinatura do signatario confere com o conteudo do documento. Com assinatura destacada
 *     (o normal no lote), o conteudo e o hash do documento na versao enfileirada; se ele mudou, falha. Tambem
 *     falha se o valor da assinatura tiver sido adulterado.
 *  2. CADEIA: o certificado do signatario chega, pela cadeia que veio no pacote, a uma ancora do truststore
 *     ICP-Brasil (SIG_GOVBR_TRUSTSTORE), dentro da validade e, por padrao, sem revogacao (CRL).
 *
 * Qualquer falha vira RegraNegocioException (422), com um codigo que diz em que etapa parou. Sem truststore,
 * falha fechada: GovBrNaoConfiguradoException (503). Nada e aceito por omissao.
 */
@Component
public class ValidadorCadeiaIcpBrasil {

    private final GovBrProperties propriedades;
    private final boolean verificarRevogacao;
    private volatile Set<TrustAnchor> ancoras;

    @Autowired
    public ValidadorCadeiaIcpBrasil(GovBrProperties propriedades) {
        this(propriedades, true);
    }

    /** Para testes: sem revogacao, porque certificados de teste nao tem CRL publicada. Producao usa o construtor acima. */
    ValidadorCadeiaIcpBrasil(GovBrProperties propriedades, boolean verificarRevogacao) {
        this.propriedades = propriedades;
        this.verificarRevogacao = verificarRevogacao;
    }

    /**
     * @param pacotePkcs7 bytes DER do SignedData devolvido pelo Gov.br
     * @param conteudo    conteudo assinado, quando a assinatura e destacada; null se o pacote traz o conteudo
     * @return o certificado do signatario (ja verificado), para o registro de auditoria
     */
    public X509Certificate validar(byte[] pacotePkcs7, byte[] conteudo) {
        if (!propriedades.icpConfigurado()) {
            throw new GovBrNaoConfiguradoException("Cadeia ICP-Brasil nao configurada (SIG_GOVBR_TRUSTSTORE)");
        }
        CMSSignedData assinado = lerPacote(pacotePkcs7, conteudo);
        X509Certificate assinante = verificarAssinatura(assinado);
        verificarCadeia(assinante, certificadosDo(assinado));
        return assinante;
    }

    private static CMSSignedData lerPacote(byte[] pacote, byte[] conteudo) {
        try {
            return conteudo == null
                    ? new CMSSignedData(pacote)
                    : new CMSSignedData(new CMSProcessableByteArray(conteudo), pacote);
        } catch (CMSException | RuntimeException e) {
            throw RegraNegocioException.of("PKCS7_ILEGIVEL", "O pacote de assinatura nao pode ser lido");
        }
    }

    /** Etapa 1: a assinatura confere com o conteudo. Devolve o certificado do signatario. */
    static X509Certificate verificarAssinatura(CMSSignedData assinado) {
        Collection<SignerInformation> signatarios = assinado.getSignerInfos().getSigners();
        if (signatarios.size() != 1) {
            throw RegraNegocioException.of("PKCS7_SEM_SIGNATARIO_UNICO",
                    "O pacote precisa ter exatamente um signatario");
        }
        SignerInformation assinatura = signatarios.iterator().next();
        Store<X509CertificateHolder> armazem = assinado.getCertificates();
        Collection<X509CertificateHolder> achados = armazem == null
                ? Collections.emptyList()
                : armazem.getMatches(assinatura.getSID());
        if (achados.isEmpty()) {
            throw RegraNegocioException.of("PKCS7_SEM_CERTIFICADO_DO_SIGNATARIO",
                    "O pacote nao traz o certificado do signatario");
        }
        X509CertificateHolder holder = achados.iterator().next();

        boolean confere;
        try {
            confere = assinatura.verify(new JcaSimpleSignerInfoVerifierBuilder().build(holder));
        } catch (CMSVerifierCertificateNotValidException e) {
            // certificado fora da validade na data da assinatura: e problema de cadeia, nao de conteudo
            throw RegraNegocioException.of("CADEIA_ICP_INVALIDA",
                    "O certificado do signatario estava fora da validade na data da assinatura");
        } catch (CMSException | GeneralSecurityException | OperatorCreationException | RuntimeException e) {
            // mensagem generica: nao diz se foi o conteudo ou o valor da assinatura que falhou
            confere = false;
        }
        if (!confere) {
            throw RegraNegocioException.of("ASSINATURA_INVALIDA",
                    "A assinatura nao confere com o documento: o conteudo mudou ou a assinatura foi adulterada");
        }
        try {
            return new JcaX509CertificateConverter().getCertificate(holder);
        } catch (GeneralSecurityException e) {
            throw RegraNegocioException.of("PKCS7_SEM_CERTIFICADO_DO_SIGNATARIO",
                    "Certificado do signatario ilegivel");
        }
    }

    /** Todos os certificados que vieram no pacote, como X.509 Java. */
    static List<X509Certificate> certificadosDo(CMSSignedData assinado) {
        List<X509Certificate> saida = new ArrayList<>();
        try {
            Store<X509CertificateHolder> armazem = assinado.getCertificates();
            if (armazem == null) return saida;
            for (X509CertificateHolder holder : armazem.getMatches(null)) {
                saida.add(new JcaX509CertificateConverter().getCertificate(holder));
            }
        } catch (GeneralSecurityException | RuntimeException e) {
            throw RegraNegocioException.of("PKCS7_ILEGIVEL", "Certificados do pacote ilegiveis");
        }
        return saida;
    }

    /** Etapa 2: a cadeia do signatario chega a uma ancora ICP-Brasil, dentro da validade. */
    void verificarCadeia(X509Certificate assinante, List<X509Certificate> certificados) {
        try {
            CertPath caminho = montarCaminho(assinante, certificados);
            PKIXParameters parametros = new PKIXParameters(ancoras());
            parametros.setRevocationEnabled(verificarRevogacao);
            CertPathValidator.getInstance("PKIX").validate(caminho, parametros);
        } catch (GeneralSecurityException e) {
            throw RegraNegocioException.of("CADEIA_ICP_INVALIDA",
                    "O certificado do signatario nao e de uma cadeia ICP-Brasil confiavel, esta fora da validade ou revogado");
        }
    }

    /**
     * Ordena do signatario para cima usando so os certificados do pacote (nunca busca na rede). A ancora
     * (raiz autoassinada do truststore) nao entra no caminho: o PKIX a usa como ponto de partida.
     */
    static CertPath montarCaminho(X509Certificate assinante, List<X509Certificate> certificados)
            throws GeneralSecurityException {
        List<X509Certificate> caminho = new ArrayList<>();
        caminho.add(assinante);
        X509Certificate atual = assinante;
        while (true) {
            X509Certificate emissor = null;
            for (X509Certificate c : certificados) {
                boolean jaNoCaminho = caminho.contains(c);
                boolean autoassinado = c.getSubjectX500Principal().equals(c.getIssuerX500Principal());
                if (!jaNoCaminho && !autoassinado
                        && c.getSubjectX500Principal().equals(atual.getIssuerX500Principal())) {
                    emissor = c;
                    break;
                }
            }
            if (emissor == null) break;
            caminho.add(emissor);
            atual = emissor;
        }
        return CertificateFactory.getInstance("X.509").generateCertPath(caminho);
    }

    private Set<TrustAnchor> ancoras() {
        Set<TrustAnchor> carregadas = ancoras;
        if (carregadas != null) return carregadas;
        try (InputStream entrada = Files.newInputStream(Path.of(propriedades.truststore()))) {
            KeyStore armazem = KeyStore.getInstance("PKCS12");
            armazem.load(entrada, propriedades.truststoreSenha().toCharArray());
            Set<TrustAnchor> novas = new HashSet<>();
            for (String alias : Collections.list(armazem.aliases())) {
                if (armazem.isCertificateEntry(alias)) {
                    novas.add(new TrustAnchor((X509Certificate) armazem.getCertificate(alias), null));
                }
            }
            if (novas.isEmpty()) {
                throw new GovBrNaoConfiguradoException("Truststore ICP-Brasil sem certificados de ancora");
            }
            ancoras = Set.copyOf(novas);
            return ancoras;
        } catch (IOException | GeneralSecurityException e) {
            // o caminho e a senha nunca vao para a mensagem
            throw new GovBrNaoConfiguradoException("Truststore ICP-Brasil ilegivel; verifique SIG_GOVBR_TRUSTSTORE e a senha");
        }
    }
}
