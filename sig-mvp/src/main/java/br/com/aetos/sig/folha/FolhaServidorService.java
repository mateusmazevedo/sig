package br.com.aetos.sig.folha;

import br.com.aetos.sig.auditoria.AuditoriaService;
import br.com.aetos.sig.importacao.LeitorPlanilha;
import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import br.com.aetos.sig.shared.error.RegraNegocioException;
import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import br.com.aetos.sig.shared.tenant.TenantContext;
import br.com.aetos.sig.shared.web.PaginaResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Folha por servidor: carga (planilha em formato LONGO, uma linha por rubrica do contracheque) e consulta.
 *
 * Formato da planilha (cabecalho sem acento, qualquer caixa): matricula, nome, cpf, secretaria, vinculo, cargo,
 * tipo (PROVENTO | GRATIFICACAO | DESCONTO | ENCARGO), codigo, descricao, valor. Ex.: o mesmo servidor aparece
 * em varias linhas, uma por rubrica. Os totais saem das rubricas: bruto = proventos + gratificacoes; deducoes =
 * descontos; encargos = encargos patronais; liquido = bruto - deducoes.
 *
 * A carga e TUDO OU NADA: qualquer linha invalida recusa o arquivo inteiro (422) com as linhas que falharam. A
 * competencia e substituida por completo. Toda consulta e carga entra na auditoria: quem viu o salario de quem.
 */
@Service
@RequiredArgsConstructor
public class FolhaServidorService {

    static final int MAX_ERROS_NA_RESPOSTA = 50;
    private static final ZoneId BRASIL = ZoneId.of("America/Sao_Paulo");

    private final JdbcTemplate jdbc;
    private final AuditoriaService auditoria;

    public record Carga(YearMonth competencia, int servidores, int rubricas) {}

    public record ItemLista(UUID id, String matricula, String nome, String cpfMascarado, String secretaria, String vinculo,
                            String cargo, BigDecimal bruto, BigDecimal encargosPatronais, BigDecimal deducoes, BigDecimal liquido) {}

    public record Rubrica(String tipo, String codigo, String descricao, BigDecimal valor) {}

    public record Detalhe(UUID id, YearMonth competencia, String matricula, String nome, String cpfMascarado, String secretaria,
                          String vinculo, String cargo, BigDecimal bruto, BigDecimal encargosPatronais, BigDecimal deducoes,
                          BigDecimal liquido, List<Rubrica> rubricas) {}

    // ------------------------------------------------------------------ carga

    @Transactional
    public Carga importar(MultipartFile arquivo, YearMonth competencia) {
        UsuarioAutenticado usuario = exigirQuemLe();
        if (arquivo == null || arquivo.isEmpty()) throw RegraNegocioException.of("ARQUIVO_VAZIO", "Escolha a planilha da folha");
        if (competencia.isAfter(YearMonth.now(BRASIL))) {
            throw RegraNegocioException.of("COMPETENCIA_FUTURA", "A competência " + competencia + " ainda não começou");
        }
        byte[] bytes;
        try {
            bytes = arquivo.getBytes();
        } catch (IOException e) {
            throw RegraNegocioException.of("ARQUIVO_ILEGIVEL", "Não foi possível ler o arquivo");
        }
        LeitorPlanilha.Planilha planilha = LeitorPlanilha.ler(arquivo.getOriginalFilename(), bytes);

        List<Map<String, Object>> erros = new ArrayList<>();
        Map<String, Servidor> servidores = new LinkedHashMap<>();
        for (LeitorPlanilha.Linha l : planilha.linhas()) {
            try {
                LinhaCarga r = lerRubrica(l.valores());
                Servidor s = servidores.computeIfAbsent(r.matricula(), m -> new Servidor(m, r.nome(), r.cpfMascarado(), r.secretaria(), r.vinculo(), r.cargo()));
                if (!s.nome.equals(r.nome()) || !s.cpfMascarado.equals(r.cpfMascarado()) || !s.secretaria.equals(r.secretaria())) {
                    throw RegraNegocioException.of("SERVIDOR_INCONSISTENTE",
                            "A matrícula " + r.matricula() + " aparece com nome, CPF ou secretaria diferentes");
                }
                s.rubricas.add(r);
            } catch (RegraNegocioException e) {
                erros.add(Map.of("linha", l.numero(), "codigo", e.getCodigo(), "motivo", e.getMessage()));
            }
        }
        if (planilha.linhas().isEmpty()) throw RegraNegocioException.of("PLANILHA_VAZIA", "A planilha não tem linhas");
        if (!erros.isEmpty()) {
            throw new RegraNegocioException("CARGA_RECUSADA",
                    "A carga foi recusada: " + erros.size() + " linha(s) com erro. Nada foi gravado.",
                    Map.of("erros", erros.subList(0, Math.min(erros.size(), MAX_ERROS_NA_RESPOSTA)), "totalErros", erros.size()));
        }

        LocalDate comp = competencia.atDay(1);
        UUID tenant = TenantContext.require();
        jdbc.update("DELETE FROM folha_servidor WHERE tenant_id = ? AND competencia = ?", tenant, Date.valueOf(comp));   // rubricas caem em cascata

        int totalRubricas = 0;
        for (Servidor s : servidores.values()) {
            BigDecimal bruto = BigDecimal.ZERO, deducoes = BigDecimal.ZERO, encargos = BigDecimal.ZERO;
            for (LinhaCarga r : s.rubricas) {
                switch (r.tipo()) {
                    case "PROVENTO", "GRATIFICACAO" -> bruto = bruto.add(r.valor());
                    case "DEDUCAO" -> deducoes = deducoes.add(r.valor());
                    case "ENCARGO" -> encargos = encargos.add(r.valor());
                    default -> throw new IllegalStateException(r.tipo());
                }
            }
            BigDecimal liquido = bruto.subtract(deducoes);
            if (liquido.signum() < 0) {
                throw RegraNegocioException.of("LIQUIDO_NEGATIVO", "Matrícula " + s.matricula + ": as deduções passam do bruto");
            }
            UUID id = jdbc.queryForObject("""
                    INSERT INTO folha_servidor (tenant_id, competencia, matricula, nome, cpf_mascarado, secretaria, vinculo, cargo,
                                                bruto, encargos_patronais, deducoes, liquido)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id""", UUID.class,
                    tenant, Date.valueOf(comp), s.matricula, s.nome, s.cpfMascarado, s.secretaria, s.vinculo, s.cargo,
                    bruto, encargos, deducoes, liquido);
            for (LinhaCarga r : s.rubricas) {
                jdbc.update("INSERT INTO folha_servidor_rubrica (tenant_id, servidor_id, tipo, codigo, descricao, valor) VALUES (?, ?, ?, ?, ?, ?)",
                        tenant, id, r.tipo(), r.codigo(), r.descricao(), r.valor());
                totalRubricas++;
            }
        }
        auditoria.registrar("FOLHA_SERVIDOR_CARGA", "FOLHA_COMPETENCIA", null,
                competencia + " · " + servidores.size() + " servidores · " + totalRubricas + " rubricas · " + nomeSeguro(arquivo.getOriginalFilename())
                        + " · sha256 " + sha256(bytes) + " · por " + usuario.username());
        return new Carga(competencia, servidores.size(), totalRubricas);
    }

    // ------------------------------------------------------------------ consulta

    @Transactional(readOnly = true)
    public List<YearMonth> competencias() {
        exigirQuemLe();
        return jdbc.queryForList("SELECT DISTINCT competencia FROM folha_servidor WHERE tenant_id = ? ORDER BY competencia DESC",
                        java.sql.Date.class, TenantContext.require())
                .stream().map(d -> YearMonth.from(d.toLocalDate())).toList();
    }

    @Transactional
    public PaginaResponse<ItemLista> listar(YearMonth competencia, String secretaria, int pagina, int tamanho) {
        exigirQuemLe();
        UUID tenant = TenantContext.require();
        String filtro = secretaria == null || secretaria.isBlank() ? null : secretaria.strip();
        Object[] args = filtro == null
                ? new Object[] {tenant, Date.valueOf(competencia.atDay(1))}
                : new Object[] {tenant, Date.valueOf(competencia.atDay(1)), filtro};
        String onde = "WHERE tenant_id = ? AND competencia = ?" + (filtro == null ? "" : " AND secretaria = ?");
        long total = jdbc.queryForObject("SELECT count(*) FROM folha_servidor " + onde, Long.class, args);
        int tam = Math.max(1, Math.min(tamanho, 100));
        int pag = Math.max(0, pagina);
        List<Object> ordem = new ArrayList<>(List.of(args));
        ordem.add(tam);
        ordem.add(pag * tam);
        List<ItemLista> itens = jdbc.query("""
                        SELECT id, matricula, nome, cpf_mascarado, secretaria, vinculo, cargo, bruto, encargos_patronais, deducoes, liquido
                          FROM folha_servidor""" + " " + onde + " ORDER BY secretaria, nome, matricula LIMIT ? OFFSET ?",
                (rs, n) -> new ItemLista(rs.getObject("id", UUID.class), rs.getString("matricula"), rs.getString("nome"),
                        rs.getString("cpf_mascarado"), rs.getString("secretaria"), rs.getString("vinculo"), rs.getString("cargo"),
                        rs.getBigDecimal("bruto"), rs.getBigDecimal("encargos_patronais"), rs.getBigDecimal("deducoes"), rs.getBigDecimal("liquido")),
                ordem.toArray());
        auditoria.registrar("FOLHA_SERVIDOR_CONSULTA", "FOLHA_COMPETENCIA", null,
                competencia + (filtro == null ? "" : " · secretaria " + filtro) + " · " + total + " registros listados");
        int paginas = (int) Math.ceil(total / (double) tam);
        return new PaginaResponse<>(itens, pag, tam, total, paginas);
    }

    @Transactional
    public Detalhe detalhe(UUID id) {
        exigirQuemLe();
        UUID tenant = TenantContext.require();
        Detalhe base = jdbc.query("""
                        SELECT id, competencia, matricula, nome, cpf_mascarado, secretaria, vinculo, cargo, bruto,
                               encargos_patronais, deducoes, liquido
                          FROM folha_servidor WHERE tenant_id = ? AND id = ?""",
                (rs, n) -> new Detalhe(rs.getObject("id", UUID.class), YearMonth.from(rs.getDate("competencia").toLocalDate()),
                        rs.getString("matricula"), rs.getString("nome"), rs.getString("cpf_mascarado"), rs.getString("secretaria"),
                        rs.getString("vinculo"), rs.getString("cargo"), rs.getBigDecimal("bruto"),
                        rs.getBigDecimal("encargos_patronais"), rs.getBigDecimal("deducoes"), rs.getBigDecimal("liquido"), List.of()),
                tenant, id).stream().findFirst().orElseThrow(() -> new RecursoNaoEncontradoException("Servidor da folha", id));
        List<Rubrica> rubricas = jdbc.query("""
                        SELECT tipo, codigo, descricao, valor FROM folha_servidor_rubrica
                         WHERE tenant_id = ? AND servidor_id = ? ORDER BY tipo, codigo, descricao""",
                (rs, n) -> new Rubrica(rs.getString("tipo"), rs.getString("codigo"), rs.getString("descricao"), rs.getBigDecimal("valor")),
                tenant, id);
        auditoria.registrar("FOLHA_SERVIDOR_CONSULTA_INDIVIDUAL", "FOLHA_SERVIDOR", id,
                base.competencia() + " · matrícula " + base.matricula() + " · " + base.cpfMascarado());
        return new Detalhe(base.id(), base.competencia(), base.matricula(), base.nome(), base.cpfMascarado(), base.secretaria(),
                base.vinculo(), base.cargo(), base.bruto(), base.encargosPatronais(), base.deducoes(), base.liquido(), rubricas);
    }

    // ------------------------------------------------------------------ apoio

    private record LinhaCarga(String matricula, String nome, String cpfMascarado, String secretaria, String vinculo, String cargo,
                            String tipo, String codigo, String descricao, BigDecimal valor) {}

    private static final class Servidor {
        final String matricula, nome, cpfMascarado, secretaria, vinculo, cargo;
        final List<LinhaCarga> rubricas = new ArrayList<>();

        Servidor(String matricula, String nome, String cpfMascarado, String secretaria, String vinculo, String cargo) {
            this.matricula = matricula;
            this.nome = nome;
            this.cpfMascarado = cpfMascarado;
            this.secretaria = secretaria;
            this.vinculo = vinculo;
            this.cargo = cargo;
        }
    }

    private static LinhaCarga lerRubrica(Map<String, String> v) {
        String matricula = obrigatorio(v, "matricula", 30, "MATRICULA_OBRIGATORIA");
        String nome = obrigatorio(v, "nome", 120, "NOME_OBRIGATORIO");
        String cpf = CpfMascara.mascarar(v.get("cpf"));
        String secretaria = obrigatorio(v, "secretaria", 120, "SECRETARIA_OBRIGATORIA");
        String vinculo = obrigatorio(v, "vinculo", 80, "VINCULO_OBRIGATORIO");
        String cargo = opcional(v, "cargo", 120);
        String tipo = tipoDe(obrigatorio(v, "tipo", 30, "TIPO_OBRIGATORIO"));
        String codigo = opcional(v, "codigo", 20);
        String descricao = obrigatorio(v, "descricao", 120, "DESCRICAO_OBRIGATORIA");
        BigDecimal valor = dinheiro(obrigatorio(v, "valor", 30, "VALOR_OBRIGATORIO"));
        return new LinhaCarga(matricula, nome, cpf, secretaria, vinculo, cargo, tipo, codigo, descricao, valor);
    }

    /** Aceita os nomes usuais de cada tipo (sem acento, qualquer caixa). */
    static String tipoDe(String texto) {
        String t = LeitorPlanilha.normalizar(texto);
        return switch (t) {
            case "provento", "proventos", "vencimento", "vencimentos", "salario", "salario_base" -> "PROVENTO";
            case "gratificacao", "gratificacoes" -> "GRATIFICACAO";
            case "desconto", "descontos", "deducao", "deducoes" -> "DEDUCAO";
            case "encargo", "encargos", "encargo_patronal", "encargos_patronais" -> "ENCARGO";
            default -> throw RegraNegocioException.of("TIPO_INVALIDO",
                    "Tipo de rubrica desconhecido: \"" + texto + "\". Use PROVENTO, GRATIFICACAO, DESCONTO ou ENCARGO");
        };
    }

    /** Valor em reais: aceita 1234,56 e 1.234,56 (formato brasileiro) e 1234.56. Sempre positivo e com 2 casas. */
    static BigDecimal dinheiro(String texto) {
        String s = texto.replace("R$", "").replace(" ", "");
        if (s.contains(",")) s = s.replace(".", "").replace(",", ".");
        try {
            BigDecimal v = new BigDecimal(s).setScale(2, RoundingMode.HALF_UP);
            if (v.signum() < 0) throw new NumberFormatException();
            if (v.compareTo(new BigDecimal("9999999999999.99")) > 0) throw new NumberFormatException();
            return v;
        } catch (NumberFormatException e) {
            throw RegraNegocioException.of("VALOR_INVALIDO", "Valor inválido: \"" + texto + "\" (use número positivo, ex.: 1.234,56)");
        }
    }

    private static String obrigatorio(Map<String, String> v, String campo, int max, String codigo) {
        String s = v.getOrDefault(campo, "").strip();
        if (s.isEmpty()) throw RegraNegocioException.of(codigo, "Coluna " + campo + " vazia");
        if (s.length() > max) throw RegraNegocioException.of("TEXTO_LONGO", "Coluna " + campo + " passa de " + max + " caracteres");
        return s;
    }

    private static String opcional(Map<String, String> v, String campo, int max) {
        String s = v.getOrDefault(campo, "").strip();
        return s.isEmpty() ? null : s.substring(0, Math.min(s.length(), max));
    }

    private static UsuarioAutenticado exigirQuemLe() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        UsuarioAutenticado u = auth instanceof JwtAuthenticationToken jwt ? UsuarioAutenticado.from(jwt.getToken()) : null;
        if (u == null || u.id() == null) throw new org.springframework.security.access.AccessDeniedException("Acesso negado");
        return u;
    }

    private static String nomeSeguro(String nome) {
        return nome == null ? "planilha" : nome.replaceAll("[\\p{Cntrl}]", "").substring(0, Math.min(nome.length(), 120));
    }

    private static String sha256(byte[] bytes) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
