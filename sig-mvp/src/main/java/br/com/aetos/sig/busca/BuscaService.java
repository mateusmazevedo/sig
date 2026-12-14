package br.com.aetos.sig.busca;

import br.com.aetos.sig.shared.error.RegraNegocioException;
import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import br.com.aetos.sig.shared.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Busca unica em processos, contratos e licitacoes. Cada dominio so entra para quem ja pode ve-lo na propria tela
 * (mesmos papeis dos controllers); a busca nao abre um atalho para dado que a tela bloquearia.
 */
@Service
@RequiredArgsConstructor
public class BuscaService {

    static final int MIN = 2;
    static final int MAX_TEXTO = 80;
    static final int LIMITE_POR_TIPO = 8;

    static final Set<String> PAPEIS_PROCESSO = Set.of("PREFEITO", "SECRETARIO", "GESTOR_CONTRATO", "FISCAL", "CONTROLE_INTERNO", "ADMIN_LOCAL", "MASTER");
    static final Set<String> PAPEIS_CONTRATO = Set.of("PREFEITO", "SECRETARIO", "GESTOR_CONTRATO", "FISCAL", "CONTROLE_INTERNO");
    static final Set<String> PAPEIS_LICITACAO = Set.of("PREFEITO", "SECRETARIO", "GESTOR_CONTRATO", "CONTROLE_INTERNO", "FINANCEIRO");

    private final JdbcTemplate jdbc;

    public record Resultado(String tipo, String titulo, String subtitulo, String rota) {}

    @Transactional(readOnly = true)
    public List<Resultado> buscar(String termo) {
        UsuarioAutenticado u = usuario();
        String q = termo == null ? "" : termo.strip();
        if (q.length() < MIN) throw RegraNegocioException.of("BUSCA_CURTA", "Digite pelo menos " + MIN + " caracteres");
        if (q.length() > MAX_TEXTO) throw RegraNegocioException.of("BUSCA_LONGA", "A busca pode ter no máximo " + MAX_TEXTO + " caracteres");

        UUID tenant = TenantContext.require();
        String like = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        String digitos = q.replaceAll("\\D", "");
        List<Resultado> out = new ArrayList<>();

        if (temAlgum(u, PAPEIS_PROCESSO)) {
            out.addAll(jdbc.query("""
                    SELECT id, numero, assunto, status_atual FROM processo
                     WHERE tenant_id = ? AND (numero ILIKE ? ESCAPE '\\' OR assunto ILIKE ? ESCAPE '\\')
                     ORDER BY numero DESC LIMIT ?""",
                    (rs, n) -> new Resultado("PROCESSO", rs.getString("numero") + " · " + rs.getString("assunto"),
                            rs.getString("status_atual"), "/processos/" + rs.getString("id")),
                    tenant, like, like, LIMITE_POR_TIPO));
        }
        if (temAlgum(u, PAPEIS_CONTRATO)) {
            String cnpj = digitos.length() == 14 ? digitos : "";
            out.addAll(jdbc.query("""
                    SELECT id, numero, ano, objeto, fornecedor_razao_social, fornecedor_cnpj FROM contrato
                     WHERE tenant_id = ? AND (numero ILIKE ? ESCAPE '\\' OR objeto ILIKE ? ESCAPE '\\'
                            OR fornecedor_razao_social ILIKE ? ESCAPE '\\' OR (? <> '' AND fornecedor_cnpj = ?))
                     ORDER BY ano DESC, numero DESC LIMIT ?""",
                    (rs, n) -> new Resultado("CONTRATO",
                            "Contrato " + rs.getString("numero") + "/" + rs.getInt("ano") + " · " + rs.getString("fornecedor_razao_social"),
                            rs.getString("objeto"), "/contratos/" + rs.getString("id")),
                    tenant, like, like, like, cnpj, cnpj, LIMITE_POR_TIPO));
        }
        if (temAlgum(u, PAPEIS_LICITACAO)) {
            out.addAll(jdbc.query("""
                    SELECT numero, objeto, etapa_atual FROM licitacao
                     WHERE tenant_id = ? AND (numero ILIKE ? ESCAPE '\\' OR objeto ILIKE ? ESCAPE '\\')
                     ORDER BY numero DESC LIMIT ?""",
                    (rs, n) -> new Resultado("LICITACAO", "Licitação " + rs.getString("numero"), rs.getString("objeto"),
                            "/licitacoes"),
                    tenant, like, like, LIMITE_POR_TIPO));
        }
        return out;
    }

    private static boolean temAlgum(UsuarioAutenticado u, Set<String> papeis) {
        return u.papeis().stream().anyMatch(papeis::contains);
    }

    private static UsuarioAutenticado usuario() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        UsuarioAutenticado u = auth instanceof JwtAuthenticationToken jwt ? UsuarioAutenticado.from(jwt.getToken()) : null;
        if (u == null || u.id() == null) throw new org.springframework.security.access.AccessDeniedException("Acesso negado");
        return u;
    }
}
