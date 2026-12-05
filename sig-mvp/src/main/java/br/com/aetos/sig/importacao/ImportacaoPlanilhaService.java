package br.com.aetos.sig.importacao;

import br.com.aetos.sig.importacao.ImportacaoDto.Carga;
import br.com.aetos.sig.importacao.ImportacaoDto.Erro;
import br.com.aetos.sig.importacao.ImportacaoDto.Resultado;
import br.com.aetos.sig.importacao.LeitorPlanilha.Linha;
import br.com.aetos.sig.importacao.LeitorPlanilha.Planilha;
import br.com.aetos.sig.secretaria.Escopo;
import br.com.aetos.sig.secretaria.EscopoSecretaria;
import br.com.aetos.sig.secretaria.Secretaria;
import br.com.aetos.sig.secretaria.SecretariaRepository;
import br.com.aetos.sig.shared.error.RegraNegocioException;
import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import br.com.aetos.sig.shared.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Motor de ingestao: le uma planilha (.xlsx ou .csv), valida linha a linha e grava no modulo fiscal escolhido.
 *
 * Isolamento e escopo (as duas barreiras):
 *  - o municipio e SEMPRE o do token (TenantContext): nenhuma coluna da planilha escolhe o tenant, e o RLS
 *    (WITH CHECK) barra qualquer gravacao fora dele;
 *  - usuario de secretaria (SECRETARIO) so grava na PROPRIA secretaria. Linha sem secretaria vai para a dele; linha que
 *    aponta para OUTRA secretaria derruba a carga inteira com 403 e nada e gravado (tentativa de gravar fora do
 *    escopo nao e "erro de digitacao"). Arrecadacao e do municipio e nao e permitida a usuario de secretaria.
 *
 * Erros de dado (numero invalido, estagios da despesa fora de ordem, secretaria nao cadastrada, linha repetida) nao
 * param a carga: a linha e recusada com o motivo e as demais entram. Gravar de novo a mesma competencia substitui os
 * valores (upsert), sem duplicar.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class ImportacaoPlanilhaService {

    static final long TAMANHO_MAXIMO = 5L * 1024 * 1024;
    static final int ERROS_RETORNADOS = 100;
    private static final BigDecimal LIMITE_VALOR = new BigDecimal("9999999999999.99");     // numeric(15,2)

    private final JdbcTemplate jdbc;
    private final SecretariaRepository secretarias;
    private final EscopoSecretaria escopo;
    private final Clock clock;
    private final br.com.aetos.sig.auditoria.AuditoriaService auditoria;

    public Resultado importar(MultipartFile arquivo, ModuloCarga modulo, YearMonth competencia, UsuarioAutenticado usuario) {
        Escopo e = escopo.atual();
        exigirPermissao(modulo, e);
        validarArquivo(arquivo, competencia);

        byte[] bytes;
        try {
            bytes = arquivo.getBytes();
        } catch (IOException ex) {
            throw RegraNegocioException.of("ARQUIVO_ILEGIVEL", "Não foi possível ler o arquivo enviado");
        }
        Planilha planilha = LeitorPlanilha.ler(arquivo.getOriginalFilename(), bytes);
        Map<String, String> colunas = mapearColunas(modulo, planilha, e);

        Map<String, Secretaria> porCodigo = new HashMap<>();
        Map<String, Secretaria> porNome = new HashMap<>();
        for (Secretaria s : secretarias.findAll()) {
            porCodigo.put(s.getCodigo().toLowerCase(Locale.ROOT), s);
            porNome.put(s.getNome().toLowerCase(Locale.ROOT), s);
        }

        List<Erro> erros = new ArrayList<>();
        List<Object[]> validas = new ArrayList<>();
        Set<UUID> secretariasDaCarga = new HashSet<>();
        Set<String> chaves = new HashSet<>();
        List<Integer> foraDoEscopo = new ArrayList<>();
        UUID tenant = TenantContext.require();
        LocalDate comp = competencia.atDay(1);
        String autor = usuario.username();
        BigDecimal obrigacao = null;     // CAIXA: obrigacoes a pagar do municipio, unica por competencia

        for (Linha linha : planilha.linhas()) {
            try {
                UUID secretariaId = null;
                String chave;
                if (modulo.porSecretaria()) {
                    Secretaria alvo = resolverSecretaria(valor(linha, colunas, "secretaria"), e, porCodigo, porNome);
                    secretariaId = alvo.getId();
                    if (!e.permite(secretariaId)) {
                        foraDoEscopo.add(linha.numero());
                        continue;
                    }
                    chave = secretariaId.toString();
                } else {
                    chave = chaveDaLinha(modulo, linha, colunas);
                }
                if (!chaves.add(chave)) {
                    throw new ErroDeLinha(modulo.porSecretaria()
                            ? "Esta secretaria já aparece em outra linha da planilha"
                            : modulo == ModuloCarga.DIVIDA_ATIVA
                                ? "Esta combinação de tributo, faixa de atraso e bairro já aparece em outra linha da planilha"
                                : "Este item (" + modulo.colunas().get(0).nome() + ") já aparece em outra linha da planilha");
                }
                if (modulo == ModuloCarga.CAIXA) {
                    obrigacao = conferirObrigacao(linha, colunas, obrigacao);
                }
                validas.add(montar(modulo, tenant, comp, secretariaId, linha, colunas, autor));
                if (secretariaId != null) {
                    secretariasDaCarga.add(secretariaId);
                }
            } catch (ErroDeLinha ex) {
                erros.add(new Erro(linha.numero(), ex.getMessage()));
            }
        }

        if (!foraDoEscopo.isEmpty()) {
            // nada foi gravado ainda: a carga inteira e recusada
            log.warn("Carga recusada por escopo: usuario={} modulo={} linhasForaDoEscopo={}", autor, modulo, foraDoEscopo.size());
            throw new AccessDeniedException("A planilha tem linhas de outra secretaria (linha " + foraDoEscopo.get(0)
                    + (foraDoEscopo.size() > 1 ? " e mais " + (foraDoEscopo.size() - 1) : "")
                    + "). Você só pode importar dados da sua própria secretaria. Nada foi importado.");
        }

        if (!validas.isEmpty()) {
            jdbc.batchUpdate(sqlUpsert(modulo), validas);
            if (obrigacao != null) {
                jdbc.update("""
                        INSERT INTO fiscal_caixa_obrigacao (tenant_id, competencia, obrigacoes_a_pagar, created_by, updated_by)
                        VALUES (?, ?, ?, ?, ?)
                        ON CONFLICT (tenant_id, competencia) DO UPDATE SET
                            obrigacoes_a_pagar = EXCLUDED.obrigacoes_a_pagar, updated_by = EXCLUDED.updated_by,
                            version = fiscal_caixa_obrigacao.version + 1""", tenant, comp, obrigacao, autor, autor);
            }
        }

        UUID cargaId = UUID.randomUUID();
        UUID secretariaDaCarga = secretariasDaCarga.size() == 1 ? secretariasDaCarga.iterator().next() : null;
        jdbc.update("""
                INSERT INTO importacao_carga (id, tenant_id, modulo, competencia, secretaria_id, arquivo_nome, arquivo_sha256,
                                              total_linhas, importadas, com_erro, usuario)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                cargaId, tenant, modulo.name(), comp, secretariaDaCarga, nomeSeguro(arquivo.getOriginalFilename()),
                sha256(bytes), planilha.linhas().size(), validas.size(), erros.size(), autor);
        auditoria.registrar(br.com.aetos.sig.auditoria.AuditoriaService.CARGA_ARQUIVO, "IMPORTACAO_CARGA", cargaId,
                modulo + " " + competencia + " · " + nomeSeguro(arquivo.getOriginalFilename()) + " · sha256 " + sha256(bytes)
                        + " · " + validas.size() + " importadas, " + erros.size() + " com erro");
        log.info("Carga importada: modulo={} competencia={} importadas={} erros={} por={}", modulo, competencia,
                validas.size(), erros.size(), autor);

        boolean truncado = erros.size() > ERROS_RETORNADOS;
        return new Resultado(cargaId, modulo, comp, planilha.linhas().size(), validas.size(), erros.size(),
                truncado ? erros.subList(0, ERROS_RETORNADOS) : erros, truncado);
    }

    /** Ultimas cargas: usuario de secretaria ve so as da propria secretaria; os demais, as do municipio. */
    @Transactional(readOnly = true)
    public List<Carga> ultimas() {
        Escopo e = escopo.atual();
        if (e.semAcesso()) {
            return List.of();
        }
        String filtro = e.restrito() ? " AND c.secretaria_id = ?" : "";
        Object[] args = e.restrito()
                ? new Object[] {TenantContext.require(), e.secretariaId()} : new Object[] {TenantContext.require()};
        return jdbc.query("""
                SELECT c.id, c.modulo, c.competencia, s.nome AS secretaria, c.arquivo_nome, c.total_linhas, c.importadas,
                       c.com_erro, c.usuario, c.criado_em
                  FROM importacao_carga c
                  LEFT JOIN secretaria s ON s.tenant_id = c.tenant_id AND s.id = c.secretaria_id
                 WHERE c.tenant_id = ?""" + filtro + " ORDER BY c.criado_em DESC LIMIT 20",
                (rs, n) -> new Carga(rs.getObject("id", UUID.class), ModuloCarga.valueOf(rs.getString("modulo")),
                        rs.getObject("competencia", LocalDate.class), rs.getString("secretaria"), rs.getString("arquivo_nome"),
                        rs.getInt("total_linhas"), rs.getInt("importadas"), rs.getInt("com_erro"), rs.getString("usuario"),
                        rs.getTimestamp("criado_em").toInstant()),
                args);
    }

    // ------------------------------------------------------------------ validacoes de entrada

    private static void exigirPermissao(ModuloCarga modulo, Escopo e) {
        if (e.semAcesso()) {
            throw new AccessDeniedException("Seu usuário não tem secretaria atribuída; peça ao administrador para vinculá-la");
        }
        if (!modulo.porSecretaria() && e.restrito()) {
            throw new AccessDeniedException("A carga de " + modulo + " é do município inteiro e não está disponível para usuário de secretaria");
        }
    }

    private void validarArquivo(MultipartFile arquivo, YearMonth competencia) {
        if (arquivo == null || arquivo.isEmpty()) {
            throw RegraNegocioException.of("ARQUIVO_VAZIO", "Envie uma planilha com dados");
        }
        if (arquivo.getSize() > TAMANHO_MAXIMO) {
            throw RegraNegocioException.of("ARQUIVO_MUITO_GRANDE", "A planilha passa de 5 MB");
        }
        if (competencia.isAfter(YearMonth.now(clock))) {
            throw RegraNegocioException.of("COMPETENCIA_FUTURA", "A competência " + competencia + " ainda não começou");
        }
    }

    /** Descobre qual coluna da planilha corresponde a cada campo do modulo (nome ou sinonimo). */
    private Map<String, String> mapearColunas(ModuloCarga modulo, Planilha planilha, Escopo e) {
        Set<String> presentes = new HashSet<>(planilha.cabecalho());
        Map<String, String> mapa = new HashMap<>();
        List<String> faltando = new ArrayList<>();
        for (ModuloCarga.Coluna c : modulo.colunas()) {
            String achada = presentes.contains(c.nome()) ? c.nome()
                    : c.sinonimos().stream().filter(presentes::contains).findFirst().orElse(null);
            if (achada != null) {
                mapa.put(c.nome(), achada);
            } else if (c.obrigatoria() && !(c.nome().equals("secretaria") && e.restrito())) {
                faltando.add(c.nome());
            }
        }
        if (!faltando.isEmpty()) {
            throw RegraNegocioException.of("COLUNAS_AUSENTES", "Faltam colunas na planilha: " + String.join(", ", faltando));
        }
        return mapa;
    }

    // ------------------------------------------------------------------ linha

    private Secretaria resolverSecretaria(String informada, Escopo e, Map<String, Secretaria> porCodigo, Map<String, Secretaria> porNome) {
        if (informada.isBlank()) {
            if (e.restrito()) {
                return secretarias.findById(e.secretariaId()).orElseThrow(() -> new ErroDeLinha("Sua secretaria não foi encontrada"));
            }
            throw new ErroDeLinha("Informe a secretaria (código ou nome)");
        }
        String chave = informada.trim().toLowerCase(Locale.ROOT);
        Secretaria s = porCodigo.getOrDefault(chave, porNome.get(chave));
        if (s == null) {
            throw new ErroDeLinha("Secretaria \"" + cortar(informada) + "\" não está cadastrada");
        }
        if (!s.isAtivo()) {
            throw new ErroDeLinha("A secretaria " + s.getNome() + " está inativa");
        }
        return s;
    }

    private Object[] montar(ModuloCarga modulo, UUID tenant, LocalDate comp, UUID secretariaId, Linha l,
                            Map<String, String> c, String autor) {
        return switch (modulo) {
            case FOLHA -> {
                int servidores = inteiro(l, c, "servidores");
                BigDecimal bruto = dinheiro(l, c, "bruto", true);
                BigDecimal encargos = dinheiro(l, c, "encargos", true);
                BigDecimal liquido = dinheiro(l, c, "liquido", true);
                BigDecimal anterior = dinheiro(l, c, "bruto_mes_anterior", false);
                if (liquido.compareTo(bruto) > 0) {
                    throw new ErroDeLinha("O líquido não pode ser maior que o bruto");
                }
                yield new Object[] {tenant, comp, secretariaId, servidores, bruto, encargos, liquido, anterior, autor, autor};
            }
            case EXECUCAO -> {
                BigDecimal dotacao = dinheiro(l, c, "dotacao_atualizada", true);
                BigDecimal empenhado = dinheiro(l, c, "empenhado", true);
                BigDecimal liquidado = dinheiro(l, c, "liquidado", true);
                BigDecimal pago = dinheiro(l, c, "pago", true);
                if (empenhado.compareTo(dotacao) > 0 || liquidado.compareTo(empenhado) > 0 || pago.compareTo(liquidado) > 0) {
                    throw new ErroDeLinha("Os estágios da despesa precisam seguir dotação ≥ empenhado ≥ liquidado ≥ pago");
                }
                yield new Object[] {tenant, comp, secretariaId, dotacao, empenhado, liquidado, pago, autor, autor};
            }
            case CAIXA -> new Object[] {tenant, comp, texto(l, c, "origem", 120), booleano(l, c, "vinculado"),
                    dinheiro(l, c, "saldo", true), autor, autor};
            case MINIMOS -> {
                BigDecimal minimo = percentual(l, c, "minimo_pct");
                BigDecimal aplicado = percentual(l, c, "aplicado_pct");
                yield new Object[] {tenant, comp, texto(l, c, "area", 120), texto(l, c, "fundamento", 80), minimo, aplicado, autor, autor};
            }
            case ARRECADACAO -> new Object[] {tenant, comp, texto(l, c, "fonte", 80),
                    dinheiro(l, c, "previsao_anual", true), dinheiro(l, c, "meta_mes", true),
                    dinheiro(l, c, "arrecadado_mes", true), dinheiro(l, c, "acumulado", true),
                    dinheiro(l, c, "acumulado_ano_anterior", false), dinheiro(l, c, "lancado_mes", false), autor, autor};
            case DIVIDA_ATIVA -> new Object[] {tenant, comp, texto(l, c, "tributo", 30).toUpperCase(Locale.ROOT),
                    faixaDeAtraso(valor(l, c, "faixa_atraso")), texto(l, c, "bairro", 80),
                    inteiro(l, c, "qtd_inscricoes"), dinheiro(l, c, "saldo_aberto", true), dinheiro(l, c, "recuperado", false),
                    autor, autor};
        };
    }

    private static String sqlUpsert(ModuloCarga modulo) {
        return switch (modulo) {
            case FOLHA -> """
                    INSERT INTO fiscal_folha_secretaria (tenant_id, competencia, secretaria_id, servidores, bruto, encargos,
                                                         liquido, bruto_mes_anterior, created_by, updated_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (tenant_id, competencia, secretaria_id) DO UPDATE SET
                        servidores = EXCLUDED.servidores, bruto = EXCLUDED.bruto, encargos = EXCLUDED.encargos,
                        liquido = EXCLUDED.liquido, bruto_mes_anterior = EXCLUDED.bruto_mes_anterior,
                        updated_by = EXCLUDED.updated_by, version = fiscal_folha_secretaria.version + 1""";
            case EXECUCAO -> """
                    INSERT INTO fiscal_execucao_secretaria (tenant_id, competencia, secretaria_id, dotacao_atualizada,
                                                            empenhado, liquidado, pago, created_by, updated_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (tenant_id, competencia, secretaria_id) DO UPDATE SET
                        dotacao_atualizada = EXCLUDED.dotacao_atualizada, empenhado = EXCLUDED.empenhado,
                        liquidado = EXCLUDED.liquidado, pago = EXCLUDED.pago,
                        updated_by = EXCLUDED.updated_by, version = fiscal_execucao_secretaria.version + 1""";
            case CAIXA -> """
                    INSERT INTO fiscal_caixa_saldo (tenant_id, competencia, origem, vinculado, saldo, created_by, updated_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (tenant_id, competencia, origem) DO UPDATE SET
                        vinculado = EXCLUDED.vinculado, saldo = EXCLUDED.saldo,
                        updated_by = EXCLUDED.updated_by, version = fiscal_caixa_saldo.version + 1""";
            case MINIMOS -> """
                    INSERT INTO fiscal_minimo_constitucional (tenant_id, competencia, area, fundamento, minimo_pct,
                                                              aplicado_pct, created_by, updated_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (tenant_id, competencia, area) DO UPDATE SET
                        fundamento = EXCLUDED.fundamento, minimo_pct = EXCLUDED.minimo_pct,
                        aplicado_pct = EXCLUDED.aplicado_pct,
                        updated_by = EXCLUDED.updated_by, version = fiscal_minimo_constitucional.version + 1""";
            case ARRECADACAO -> """
                    INSERT INTO fiscal_receita_fonte (tenant_id, competencia, fonte, previsao_anual, meta_mes, arrecadado_mes,
                                                      acumulado, acumulado_ano_anterior, lancado_mes, created_by, updated_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (tenant_id, competencia, fonte) DO UPDATE SET
                        previsao_anual = EXCLUDED.previsao_anual, meta_mes = EXCLUDED.meta_mes,
                        arrecadado_mes = EXCLUDED.arrecadado_mes, acumulado = EXCLUDED.acumulado,
                        acumulado_ano_anterior = EXCLUDED.acumulado_ano_anterior, lancado_mes = EXCLUDED.lancado_mes,
                        updated_by = EXCLUDED.updated_by, version = fiscal_receita_fonte.version + 1""";
            case DIVIDA_ATIVA -> """
                    INSERT INTO divida_ativa (tenant_id, competencia, tributo, faixa_atraso, bairro, qtd_inscricoes,
                                              saldo_aberto, recuperado, created_by, updated_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (tenant_id, competencia, tributo, faixa_atraso, bairro) DO UPDATE SET
                        qtd_inscricoes = EXCLUDED.qtd_inscricoes, saldo_aberto = EXCLUDED.saldo_aberto,
                        recuperado = EXCLUDED.recuperado,
                        updated_by = EXCLUDED.updated_by, version = divida_ativa.version + 1""";
        };
    }

    // ------------------------------------------------------------------ celulas

    /** Erro de uma linha: ela e recusada com a mensagem, e a carga segue com as demais. */
    private static final class ErroDeLinha extends RuntimeException {
        ErroDeLinha(String mensagem) {
            super(mensagem, null, false, false);
        }
    }

    private static String valor(Linha l, Map<String, String> c, String campo) {
        String coluna = c.get(campo);
        String v = coluna == null ? null : l.valores().get(coluna);
        return v == null ? "" : v.trim();
    }

    private static String texto(Linha l, Map<String, String> c, String campo, int max) {
        String v = valor(l, c, campo);
        if (v.isEmpty()) {
            throw new ErroDeLinha("O campo " + campo + " está vazio");
        }
        if (v.length() > max) {
            throw new ErroDeLinha("O campo " + campo + " passa de " + max + " caracteres");
        }
        return v;
    }

    private static BigDecimal dinheiro(Linha l, Map<String, String> c, String campo, boolean obrigatorio) {
        String v = valor(l, c, campo);
        if (v.isEmpty()) {
            if (obrigatorio) {
                throw new ErroDeLinha("O campo " + campo + " está vazio");
            }
            return BigDecimal.ZERO.setScale(2);
        }
        BigDecimal d;
        try {
            d = decimal(v).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException e) {
            throw new ErroDeLinha("Valor inválido em " + campo + ": \"" + cortar(v) + "\"");
        }
        if (d.signum() < 0) {
            throw new ErroDeLinha("O campo " + campo + " não pode ser negativo");
        }
        if (d.compareTo(LIMITE_VALOR) > 0) {
            throw new ErroDeLinha("O valor de " + campo + " é grande demais");
        }
        return d;
    }

    /** "sim/nao", "s/n", "true/false", "1/0" (sem acento e sem diferenciar maiusculas). */
    private static boolean booleano(Linha l, Map<String, String> c, String campo) {
        String v = java.text.Normalizer.normalize(valor(l, c, campo), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        return switch (v) {
            case "sim", "s", "true", "verdadeiro", "1", "x" -> true;
            case "nao", "n", "false", "falso", "0" -> false;
            default -> throw new ErroDeLinha("O campo " + campo + " deve ser sim ou não");
        };
    }

    /** Percentual de 0 a 100, com "%" opcional ("27,4%", "25"). */
    private static BigDecimal percentual(Linha l, Map<String, String> c, String campo) {
        String v = valor(l, c, campo).replace("%", "");
        if (v.isBlank()) {
            throw new ErroDeLinha("O campo " + campo + " está vazio");
        }
        BigDecimal d;
        try {
            d = decimal(v).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException e) {
            throw new ErroDeLinha("Percentual inválido em " + campo + ": \"" + cortar(v) + "\"");
        }
        if (d.signum() < 0 || d.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new ErroDeLinha("O campo " + campo + " deve estar entre 0 e 100");
        }
        return d;
    }

    /** Valor de obrigacoes a pagar da linha (se houver) conferido com o das linhas anteriores. */
    private static BigDecimal conferirObrigacao(Linha l, Map<String, String> c, BigDecimal anterior) {
        if (valor(l, c, "obrigacoes_a_pagar").isEmpty()) {
            return anterior;
        }
        BigDecimal v = dinheiro(l, c, "obrigacoes_a_pagar", true);
        if (anterior != null && anterior.compareTo(v) != 0) {
            throw new ErroDeLinha("As obrigações a pagar divergem das de outra linha (o valor é único por competência)");
        }
        return v;
    }

    /** Chave de duplicidade da linha: a primeira coluna, ou (tributo, faixa, bairro) na divida ativa. */
    private static String chaveDaLinha(ModuloCarga modulo, Linha l, Map<String, String> c) {
        if (modulo == ModuloCarga.DIVIDA_ATIVA) {
            return (texto(l, c, "tributo", 30) + "|" + faixaDeAtraso(valor(l, c, "faixa_atraso")) + "|" + texto(l, c, "bairro", 80))
                    .toLowerCase(Locale.ROOT);
        }
        return texto(l, c, modulo.colunas().get(0).nome(), 120).toLowerCase(Locale.ROOT);
    }

    /** Codigo da faixa de atraso a partir do codigo ou do texto da planilha; outra coisa e erro da linha. */
    static String faixaDeAtraso(String informada) {
        String s = java.text.Normalizer.normalize(informada, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replaceAll("\\s*[-–—]\\s*", " a ").replaceAll("[^a-z0-9]", "");
        if (s.matches("^(ate|0a)?90(dias)?$")) return "ATE_90_DIAS";
        if (s.matches("^91a180(dias)?$")) return "91_A_180_DIAS";
        if (s.matches("^181a365(dias)?$")) return "181_A_365_DIAS";
        if (s.matches("^(acimade|acima|maisde|mais|maiorque|apos)?365(dias)?$")) return "ACIMA_365_DIAS";
        throw new ErroDeLinha("Faixa de atraso inválida: \"" + cortar(informada)
                + "\" (use até 90 dias, 91 a 180, 181 a 365 ou acima de 365)");
    }

    private static int inteiro(Linha l, Map<String, String> c, String campo) {
        BigDecimal d = dinheiro(l, c, campo, true);
        if (d.stripTrailingZeros().scale() > 0 || d.compareTo(BigDecimal.valueOf(10_000_000)) > 0) {
            throw new ErroDeLinha("O campo " + campo + " deve ser um número inteiro");
        }
        return d.intValueExact();
    }

    /** Aceita "1234.56", "1.234,56", "1,234.56", "R$ 1.234,56" e "1.234" (milhar brasileiro). */
    static BigDecimal decimal(String bruto) {
        String s = bruto.replace("R$", "").replace(" ", "").replace(" ", "").trim();
        if (s.isEmpty()) {
            throw new NumberFormatException("vazio");
        }
        boolean ponto = s.contains(".");
        boolean virgula = s.contains(",");
        if (ponto && virgula) {
            s = s.lastIndexOf(',') > s.lastIndexOf('.') ? s.replace(".", "").replace(',', '.') : s.replace(",", "");
        } else if (virgula) {
            s = s.replace(',', '.');
        } else if (ponto && s.matches("-?\\d{1,3}(\\.\\d{3})+")) {
            s = s.replace(".", "");
        }
        return new BigDecimal(s);
    }

    private static String cortar(String s) {
        return s.length() <= 40 ? s : s.substring(0, 39) + "…";
    }

    private static String nomeSeguro(String nome) {
        String n = nome == null ? "planilha" : nome.replaceAll("[\\p{Cntrl}/\\\\]", "_");
        return n.length() > 255 ? n.substring(0, 255) : n;
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
