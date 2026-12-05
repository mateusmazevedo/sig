package br.com.aetos.sig.tenant;

import br.com.aetos.sig.auth.DominioResolver;
import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import br.com.aetos.sig.shared.tenant.TenantCatalogoRepository;
import br.com.aetos.sig.shared.tenant.TenantCatalogoRepository.TenantResumo;
import br.com.aetos.sig.shared.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Tema do municipio. O valor vem de tenant.config e e SANEADO aqui antes de sair: cor so no formato
 * #RRGGBB (com padrao se invalida) e brasao so com http(s). Quem administra o tema nao consegue,
 * por engano ou de proposito, injetar CSS ou "javascript:" nos clientes.
 */
@Service
@RequiredArgsConstructor
public class TemaService {

    static final String COR_PADRAO = "#1e3a5f";
    private static final Pattern HEX = Pattern.compile("^#[0-9a-fA-F]{6}$");

    private final TenantCatalogoRepository tenants;

    /** Rota publica (tela de login): identifica o municipio pelo subdominio. 404 para qualquer dominio desconhecido. */
    public TemaDto.Resposta paraDominio(String dominio) {
        String d = dominio == null ? null : dominio.trim().toLowerCase(Locale.ROOT);
        if (!DominioResolver.valido(d)) {
            throw naoEncontrado();
        }
        return tenants.porSubdominio(d).map(TemaService::montar).orElseThrow(TemaService::naoEncontrado);
    }

    /** Rota autenticada: o municipio do token. */
    public TemaDto.Resposta doTenantAtual() {
        return tenants.porId(TenantContext.require()).map(TemaService::montar).orElseThrow(TemaService::naoEncontrado);
    }

    private static TemaDto.Resposta montar(TenantResumo t) {
        return new TemaDto.Resposta(
                t.nome(),
                urlSegura(t.brasaoUrl()),
                new TemaDto.Cores(cor(t.corPrimaria(), COR_PADRAO), cor(t.corSecundaria(), null)));
    }

    private static String cor(String valor, String padrao) {
        return valor != null && HEX.matcher(valor).matches() ? valor.toLowerCase(Locale.ROOT) : padrao;
    }

    private static String urlSegura(String url) {
        if (url == null || url.isBlank()) return null;
        try {
            URI uri = URI.create(url.trim());
            String esquema = uri.getScheme();
            boolean absolutaSegura = "https".equalsIgnoreCase(esquema) || "http".equalsIgnoreCase(esquema);
            boolean relativa = esquema == null && url.startsWith("/") && !url.startsWith("//");
            return absolutaSegura || relativa ? url.trim() : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static RecursoNaoEncontradoException naoEncontrado() {
        return new RecursoNaoEncontradoException("Municipio nao encontrado");
    }
}
