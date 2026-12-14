package br.com.aetos.sig.auditoria;

import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import br.com.aetos.sig.shared.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Trilha de auditoria (Modulo 2.6). A gravacao entra na MESMA transacao da acao auditada: se a acao desfaz, o log
 * desfaz junto (nao existe log de coisa que nao aconteceu); se a acao vale, o log vale. O municipio e sempre o do
 * contexto (TenantContext) e o RLS barra qualquer outro; o usuario vem do token, nunca de parametro.
 */
@Service
@RequiredArgsConstructor
public class AuditoriaService {

    public static final String DESPACHO = "DESPACHO";
    public static final String ENCAMINHAMENTO = "ENCAMINHAMENTO";
    public static final String ASSINATURA_LOTE_CRIADO = "ASSINATURA_LOTE_CRIADO";
    public static final String ASSINATURA_LOTE_AUTORIZADO = "ASSINATURA_LOTE_AUTORIZADO";
    public static final String CARGA_ARQUIVO = "CARGA_ARQUIVO";
    public static final String DOSSIE_TCE = "DOSSIE_TCE";
    public static final String ASSINATURA_ICP_BRASIL = "ASSINATURA_ICP_BRASIL";
    public static final String ASSINATURA_FALHOU = "ASSINATURA_FALHOU";

    static final int DETALHE_MAX = 500;

    private final JdbcTemplate jdbc;
    private final AuditoriaLogRepository log;

    /** Grava um evento. Exige transacao (a do chamador): sem ela o INSERT nao teria o tenant do RLS. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(String acao, String entidade, UUID entidadeId, String detalhe) {
        UsuarioAutenticado u = usuarioAtual();
        jdbc.update("""
                INSERT INTO auditoria_log (tenant_id, acao, entidade, entidade_id, usuario_id, usuario_email, detalhe)
                VALUES (?, ?, ?, ?, ?, ?, ?)""",
                TenantContext.require(), acao, entidade, entidadeId,
                u == null ? null : u.id(), u == null ? null : u.username(), cortar(detalhe));
    }

    @Transactional(readOnly = true)
    public List<AuditoriaLog> eventosDe(String entidade, UUID entidadeId) {
        return log.findByEntidadeAndEntidadeIdOrderByDataHoraAscIdAsc(entidade, entidadeId);
    }

    @Transactional(readOnly = true)
    public List<AuditoriaLog> eventosDe(String entidade, java.util.Collection<UUID> ids) {
        return ids.isEmpty() ? List.of() : log.findByEntidadeAndEntidadeIdInOrderByDataHoraAscIdAsc(entidade, ids);
    }

    private static String cortar(String s) {
        return s == null ? null : s.length() <= DETALHE_MAX ? s : s.substring(0, DETALHE_MAX - 1) + "…";
    }

    private static UsuarioAutenticado usuarioAtual() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth instanceof JwtAuthenticationToken jwt ? UsuarioAutenticado.from(jwt.getToken()) : null;
    }
}
