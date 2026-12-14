package br.com.aetos.sig.processo;

import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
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

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Acompanhamento de processo (marca por usuario), anotacoes internas e alertas de prazo por mesa. */
@Service
@RequiredArgsConstructor
public class ProcessoAcompanhamentoService {

    static final int TEXTO_MAX = 1000;
    static final int DIAS_MAX = 60;

    private final JdbcTemplate jdbc;

    public record Acompanhado(UUID id, String numero, String assunto, String statusAtual, String mesaAtual, Instant prazoFinal) {}
    public record Anotacao(UUID id, String autorEmail, String texto, Instant criadoEm) {}
    public record ItemAlerta(UUID id, String numero, String assunto, String statusAtual, Instant prazoFinal, boolean vencido) {}
    public record GrupoAlerta(String mesa, int total, int vencidos, List<ItemAlerta> processos) {}

    @Transactional
    public void acompanhar(UUID processoId, boolean ligar) {
        UsuarioAutenticado u = usuario();
        exigirProcesso(processoId);
        UUID tenant = TenantContext.require();
        if (ligar) {
            jdbc.update("""
                    INSERT INTO processo_acompanhamento (tenant_id, processo_id, usuario_id) VALUES (?, ?, ?)
                    ON CONFLICT (tenant_id, processo_id, usuario_id) DO NOTHING""", tenant, processoId, u.id());
        } else {
            jdbc.update("DELETE FROM processo_acompanhamento WHERE tenant_id = ? AND processo_id = ? AND usuario_id = ?",
                    tenant, processoId, u.id());
        }
    }

    @Transactional(readOnly = true)
    public boolean estaAcompanhando(UUID processoId) {
        UsuarioAutenticado u = usuario();
        Integer n = jdbc.queryForObject("SELECT count(*) FROM processo_acompanhamento WHERE tenant_id = ? AND processo_id = ? AND usuario_id = ?",
                Integer.class, TenantContext.require(), processoId, u.id());
        return n != null && n > 0;
    }

    @Transactional(readOnly = true)
    public List<Acompanhado> meusAcompanhados() {
        UsuarioAutenticado u = usuario();
        return jdbc.query("""
                        SELECT p.id, p.numero, p.assunto, p.status_atual, p.mesa_atual, p.prazo_final
                          FROM processo_acompanhamento a JOIN processo p ON p.tenant_id = a.tenant_id AND p.id = a.processo_id
                         WHERE a.tenant_id = ? AND a.usuario_id = ?
                         ORDER BY p.prazo_final NULLS LAST, p.numero DESC""",
                (rs, n) -> new Acompanhado(rs.getObject("id", UUID.class), rs.getString("numero"), rs.getString("assunto"),
                        rs.getString("status_atual"), rs.getString("mesa_atual"), instante(rs.getTimestamp("prazo_final"))),
                TenantContext.require(), u.id());
    }

    @Transactional(readOnly = true)
    public List<Anotacao> anotacoes(UUID processoId) {
        exigirProcesso(processoId);
        return jdbc.query("""
                        SELECT id, autor_email, texto, criado_em FROM processo_anotacao
                         WHERE tenant_id = ? AND processo_id = ? ORDER BY criado_em""",
                (rs, n) -> new Anotacao(rs.getObject("id", UUID.class), rs.getString("autor_email"), rs.getString("texto"),
                        instante(rs.getTimestamp("criado_em"))),
                TenantContext.require(), processoId);
    }

    @Transactional
    public Anotacao anotar(UUID processoId, String texto) {
        UsuarioAutenticado u = usuario();
        exigirProcesso(processoId);
        String t = texto == null ? "" : texto.strip();
        if (t.isEmpty()) throw RegraNegocioException.of("ANOTACAO_VAZIA", "Escreva a anotação");
        if (t.length() > TEXTO_MAX) throw RegraNegocioException.of("ANOTACAO_LONGA", "A anotação pode ter no máximo " + TEXTO_MAX + " caracteres");
        UUID id = jdbc.queryForObject("""
                        INSERT INTO processo_anotacao (tenant_id, processo_id, autor_usuario_id, autor_email, texto)
                        VALUES (?, ?, ?, ?, ?) RETURNING id""", UUID.class,
                TenantContext.require(), processoId, u.id(), u.username(), t);
        return new Anotacao(id, u.username(), t, Instant.now());
    }

    /**
     * Processos com prazo dentro de {@code dias} (ou ja vencidos), agrupados por mesa, a mais critica primeiro.
     * Sem prazo, o processo nao entra: alerta de prazo so existe onde ha prazo.
     */
    @Transactional(readOnly = true)
    public List<GrupoAlerta> alertasDePrazo(int dias) {
        if (dias < 0 || dias > DIAS_MAX) throw RegraNegocioException.of("DIAS_INVALIDOS", "Use de 0 a " + DIAS_MAX + " dias");
        List<Map<String, Object>> linhas = jdbc.queryForList("""
                        SELECT id, numero, assunto, status_atual, mesa_atual, prazo_final
                          FROM processo
                         WHERE tenant_id = ? AND prazo_final IS NOT NULL AND prazo_final <= now() + make_interval(days => ?)
                         ORDER BY prazo_final""", TenantContext.require(), dias);
        Map<String, GrupoAlerta> grupos = new LinkedHashMap<>();
        Map<String, List<ItemAlerta>> itens = new LinkedHashMap<>();
        Map<String, int[]> contagem = new LinkedHashMap<>();
        Instant agora = Instant.now();
        for (Map<String, Object> l : linhas) {
            String mesa = (String) l.get("mesa_atual");
            Instant prazo = instante((Timestamp) l.get("prazo_final"));
            boolean vencido = prazo.isBefore(agora);
            itens.computeIfAbsent(mesa, k -> new ArrayList<>()).add(new ItemAlerta((UUID) l.get("id"), (String) l.get("numero"),
                    (String) l.get("assunto"), (String) l.get("status_atual"), prazo, vencido));
            int[] c = contagem.computeIfAbsent(mesa, k -> new int[2]);
            c[0]++;
            if (vencido) c[1]++;
        }
        for (String mesa : itens.keySet()) {
            int[] c = contagem.get(mesa);
            grupos.put(mesa, new GrupoAlerta(mesa, c[0], c[1], itens.get(mesa)));
        }
        // mais vencidos primeiro, depois mais processos
        return grupos.values().stream()
                .sorted((a, b) -> a.vencidos() != b.vencidos() ? Integer.compare(b.vencidos(), a.vencidos()) : Integer.compare(b.total(), a.total()))
                .toList();
    }

    private void exigirProcesso(UUID processoId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM processo WHERE tenant_id = ? AND id = ?", Integer.class,
                TenantContext.require(), processoId);
        if (n == null || n == 0) throw new RecursoNaoEncontradoException("Processo", processoId);
    }

    private static Instant instante(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private static UsuarioAutenticado usuario() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        UsuarioAutenticado u = auth instanceof JwtAuthenticationToken jwt ? UsuarioAutenticado.from(jwt.getToken()) : null;
        if (u == null || u.id() == null) throw new org.springframework.security.access.AccessDeniedException("Acesso negado");
        return u;
    }
}
