package br.com.aetos.sig.processo;

import br.com.aetos.sig.auditoria.AuditoriaService;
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
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Anexos de processo. O tipo vem de uma LISTA FECHADA e e conferido pelo conteudo (assinatura do arquivo), nunca so
 * pelo que o cliente declara; o nome e normalizado; o hash SHA-256 e calculado aqui. O envio entra na trilha de
 * auditoria na mesma transacao. Isolamento por municipio: tenant_id explicito + RLS; processo de outro municipio
 * nao existe para quem pergunta (404).
 */
@Service
@RequiredArgsConstructor
public class AnexoService {

    public static final long TAMANHO_MAXIMO = 10L * 1024 * 1024;
    static final int MAX_POR_PROCESSO = 50;
    public static final String AUDITORIA_ENVIADO = "ANEXO_ENVIADO";

    /** Extensao -> tipo canonico + como reconhecer o conteudo. Tudo fora desta lista e recusado. */
    private record Tipo(String contentType, boolean visualizavel) {}

    private static final Map<String, Tipo> TIPOS = Map.of(
            "pdf", new Tipo("application/pdf", true),
            "png", new Tipo("image/png", true),
            "jpg", new Tipo("image/jpeg", true),
            "jpeg", new Tipo("image/jpeg", true),
            "txt", new Tipo("text/plain", false),
            "docx", new Tipo("application/vnd.openxmlformats-officedocument.wordprocessingml.document", false),
            "xlsx", new Tipo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", false));

    private final JdbcTemplate jdbc;
    private final AuditoriaService auditoria;

    @Transactional
    public AnexoDto.Item enviar(UUID processoId, MultipartFile arquivo) {
        UUID tenant = TenantContext.require();
        if (arquivo == null || arquivo.isEmpty()) {
            throw RegraNegocioException.of("ANEXO_VAZIO", "Escolha um arquivo para anexar.");
        }
        if (arquivo.getSize() > TAMANHO_MAXIMO) {
            throw RegraNegocioException.of("ANEXO_GRANDE", "O arquivo passa do limite de 10 MB.");
        }
        exigirProcesso(tenant, processoId);
        Integer qtd = jdbc.queryForObject("SELECT count(*) FROM processo_anexo WHERE tenant_id = ? AND processo_id = ?", Integer.class, tenant, processoId);
        if (qtd != null && qtd >= MAX_POR_PROCESSO) {
            throw RegraNegocioException.of("ANEXO_LIMITE", "Este processo já tem " + MAX_POR_PROCESSO + " anexos.");
        }

        String nome = normalizarNome(arquivo.getOriginalFilename());
        Tipo tipo = TIPOS.get(extensao(nome));
        byte[] dados;
        try {
            dados = arquivo.getBytes();
        } catch (IOException e) {
            throw RegraNegocioException.of("ANEXO_ILEGIVEL", "Não foi possível ler o arquivo enviado.");
        }
        if (tipo == null || !conteudoCombina(extensao(nome), dados)) {
            throw RegraNegocioException.of("ANEXO_TIPO", "Tipo de arquivo não aceito. Envie PDF, PNG, JPG, TXT, DOCX ou XLSX válidos.");
        }

        String hash = sha256(dados);
        UsuarioAutenticado u = usuarioAtual();
        UUID id = jdbc.queryForObject("""
                INSERT INTO processo_anexo (tenant_id, processo_id, nome_arquivo, content_type, tamanho_bytes, hash_sha256, dados_blob,
                                            usuario_criacao_id, usuario_criacao)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id""", UUID.class,
                tenant, processoId, nome, tipo.contentType(), (long) dados.length, hash, dados,
                u == null ? null : u.id(), u == null ? null : u.username());
        auditoria.registrar(AUDITORIA_ENVIADO, "PROCESSO", processoId, nome + " · " + dados.length + " bytes · sha256 " + hash);
        return listar(processoId).stream().filter(a -> a.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<AnexoDto.Item> listar(UUID processoId) {
        UUID tenant = TenantContext.require();
        exigirProcesso(tenant, processoId);
        return jdbc.query("""
                SELECT id, processo_id, nome_arquivo, content_type, tamanho_bytes, hash_sha256, usuario_criacao, data_criacao
                  FROM processo_anexo WHERE tenant_id = ? AND processo_id = ? ORDER BY data_criacao, id""",
                (rs, n) -> new AnexoDto.Item(rs.getObject("id", UUID.class), rs.getObject("processo_id", UUID.class),
                        rs.getString("nome_arquivo"), rs.getString("content_type"), rs.getLong("tamanho_bytes"),
                        rs.getString("hash_sha256"), rs.getString("usuario_criacao"),
                        rs.getTimestamp("data_criacao").toInstant(), visualizavel(rs.getString("content_type"))),
                tenant, processoId);
    }

    /** Conteudo + metadados para o download. Anexo de outro processo ou de outro municipio: 404. */
    @Transactional(readOnly = true)
    public Arquivo baixar(UUID processoId, UUID anexoId) {
        UUID tenant = TenantContext.require();
        List<Arquivo> r = jdbc.query("""
                SELECT nome_arquivo, content_type, dados_blob FROM processo_anexo
                 WHERE tenant_id = ? AND processo_id = ? AND id = ?""",
                (rs, n) -> new Arquivo(rs.getString("nome_arquivo"), rs.getString("content_type"), rs.getBytes("dados_blob")),
                tenant, processoId, anexoId);
        if (r.isEmpty()) {
            throw new RecursoNaoEncontradoException("Anexo", anexoId);
        }
        return r.get(0);
    }

    public record Arquivo(String nome, String contentType, byte[] conteudo) {
        public boolean visualizavel() {
            return AnexoService.visualizavel(contentType);
        }
    }

    static boolean visualizavel(String contentType) {
        return "application/pdf".equals(contentType) || "image/png".equals(contentType) || "image/jpeg".equals(contentType);
    }

    private void exigirProcesso(UUID tenant, UUID processoId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM processo WHERE tenant_id = ? AND id = ?", Integer.class, tenant, processoId);
        if (n == null || n == 0) {
            throw new RecursoNaoEncontradoException("Processo", processoId);
        }
    }

    /** Sem caminho, sem controle, ate 255 caracteres; "relatorio final.pdf" continua legivel. */
    static String normalizarNome(String original) {
        String n = original == null ? "" : original.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("\\p{Cntrl}", "").trim();
        if (n.isEmpty() || n.startsWith(".")) {
            n = "anexo" + n;
        }
        return n.length() <= 255 ? n : n.substring(n.length() - 255);
    }

    static String extensao(String nome) {
        int i = nome.lastIndexOf('.');
        return i < 0 ? "" : nome.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    /** Assinatura do arquivo: o que o cliente chama de PDF tem de comecar como PDF. */
    static boolean conteudoCombina(String ext, byte[] d) {
        return switch (ext) {
            case "pdf" -> comeca(d, '%', 'P', 'D', 'F', '-');
            case "png" -> comeca(d, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A);
            case "jpg", "jpeg" -> comeca(d, 0xFF, 0xD8, 0xFF);
            case "docx", "xlsx" -> comeca(d, 'P', 'K', 0x03, 0x04);
            case "txt" -> semBinario(d);
            default -> false;
        };
    }

    private static boolean comeca(byte[] d, int... assinatura) {
        if (d.length < assinatura.length) {
            return false;
        }
        for (int i = 0; i < assinatura.length; i++) {
            if ((d[i] & 0xFF) != assinatura[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean semBinario(byte[] d) {
        for (int i = 0; i < Math.min(d.length, 4096); i++) {
            if (d[i] == 0) {
                return false;
            }
        }
        return true;
    }

    static String sha256(byte[] dados) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(dados));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static UsuarioAutenticado usuarioAtual() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth instanceof JwtAuthenticationToken jwt ? UsuarioAutenticado.from(jwt.getToken()) : null;
    }
}
