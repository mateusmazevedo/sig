package br.com.aetos.sig.relatorio;

import br.com.aetos.sig.auditoria.AuditoriaLog;
import br.com.aetos.sig.auditoria.AuditoriaService;
import br.com.aetos.sig.contrato.ContratoDto;
import br.com.aetos.sig.contrato.ContratoService;
import br.com.aetos.sig.processo.Processo;
import br.com.aetos.sig.processo.ProcessoDto;
import br.com.aetos.sig.processo.ProcessoRepository;
import br.com.aetos.sig.processo.ProcessoService;
import br.com.aetos.sig.relatorio.RelatorioPdfService.Relatorio;
import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Dossie TCE (Modulo 2.6): PDF cronologico, pensado para entregar a um auditor (TCE, controle interno, MP).
 *
 * Conteudo, sempre em ordem cronologica: identificacao, tramitacao (cada despacho: de onde, quem, quando, quanto
 * tempo ficou, motivo), assinaturas eletronicas (versao e hash do documento) e a trilha de auditoria do SIG. O
 * fecho traz quem gerou, quando e um SHA-256 calculado sobre TODAS as linhas impressas: qualquer alteracao num
 * dado muda o codigo, e reemitir o dossie com os mesmos dados produz o mesmo codigo.
 *
 * A emissao do proprio dossie entra na trilha de auditoria (DOSSIE_TCE): por isso o service e gravavel (sem
 * readOnly) e o evento NAO entra no codigo desta emissao (so nas seguintes). Processo de outro municipio e 404.
 */
@Service
@RequiredArgsConstructor
public class DossieTceService {

    private static final ZoneId BRASILIA = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");
    private static final String[] CAB_TRAMITACAO =
            {"Data/hora", "De (status · mesa)", "Ação", "Responsável", "Para (status · mesa)", "Tempo na mesa", "Motivo"};
    private static final float[] LARG_TRAMITACAO = {1.7f, 2.4f, 1.4f, 2f, 2.4f, 1.3f, 3f};
    private static final String[] CAB_AUDITORIA = {"Data/hora", "Ação", "Usuário", "Detalhe"};
    private static final float[] LARG_AUDITORIA = {1.7f, 2f, 2.4f, 5.5f};

    private final RelatorioPdfService pdf;
    private final ProcessoService processos;
    private final ProcessoRepository processoRepo;
    private final ContratoService contratos;
    private final AuditoriaService auditoria;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    private record Assinatura(UUID loteId, int versao, String hash, String estado, String motivo, Instant assinadoEm,
                              Instant criadoEm) {}

    // ------------------------------------------------------------------ processo

    @Transactional
    public ArquivoPdf processo(UUID id) {
        ProcessoDto.LinhaDoTempo l = processos.linhaDoTempo(id);   // 404 se nao existir (ou for de outro municipio)
        Processo p = processoRepo.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Processo", id));
        List<AuditoriaLog> eventos = auditoria.eventosDe("PROCESSO", id);
        List<Assinatura> assinaturas = assinaturasDe(id);

        List<String> linhas = new ArrayList<>();      // tudo o que vai impresso entra no codigo de integridade
        Relatorio r = RelatorioPdfService.relatorio("Dossiê TCE · Processo " + p.getNumero(), p.getAssunto())
                .paisagem()
                .secao("1. Identificação do processo")
                .ficha(identificacao(p, linhas));
        secaoTramitacao(r, "2. Tramitação (cronologia completa)", l, linhas);
        secaoAssinaturas(r, "3. Assinaturas eletrônicas", assinaturas, linhas);
        secaoAuditoria(r, "4. Trilha de auditoria do SIG", eventos, linhas);
        fecho(r, "PROCESSO", id, linhas);
        return new ArquivoPdf("dossie-tce-processo-" + seguro(p.getNumero()) + ".pdf", pdf.gerar(r));
    }

    // ------------------------------------------------------------------ contrato

    @Transactional
    public ArquivoPdf contrato(UUID id) {
        ContratoDto.Resposta c = contratos.buscar(id);   // respeita o escopo de secretaria; 404 se nao existir
        List<ContratoDto.AditivoResposta> aditivos = contratos.listarAditivos(id);
        List<Processo> doContrato = processoRepo.findByContratoIdOrderByCreatedAtAsc(id);

        List<String> linhas = new ArrayList<>();
        List<String[]> ficha = List.of(
                par(linhas, "Contrato", c.numero() + "/" + c.ano()),
                par(linhas, "Objeto", c.objeto()),
                par(linhas, "Modalidade", String.valueOf(c.modalidade())),
                par(linhas, "Secretaria", c.secretariaNome()),
                par(linhas, "Fornecedor", c.fornecedorRazaoSocial() + " (CNPJ " + c.fornecedorCnpj() + ")"),
                par(linhas, "Valor inicial", moeda(c.valorInicial())),
                par(linhas, "Valor atual", moeda(c.valorAtual())),
                par(linhas, "Acréscimo acumulado", moeda(c.acrescimoAcumulado()) + " (limite legal "
                        + moeda(c.limiteAcrescimoValor()) + ")"),
                par(linhas, "Vigência", c.vigenciaInicio() + " a " + c.vigenciaFimAtual()
                        + " (máximo legal " + c.vigenciaMaximaLegal() + ")"),
                par(linhas, "Situação", String.valueOf(c.status())),
                par(linhas, "Gestor / Fiscal", nvl(c.gestorUsuario()) + " / " + nvl(c.fiscalUsuario())));

        Relatorio r = RelatorioPdfService.relatorio("Dossiê TCE · Contrato " + c.numero() + "/" + c.ano(), c.objeto())
                .paisagem()
                .secao("1. Identificação do contrato")
                .ficha(ficha)
                .secao("2. Aditivos (ordem cronológica)");
        List<String[]> linhasAditivos = aditivos.stream().map(a -> new String[] {
                String.valueOf(a.numeroAditivo()), String.valueOf(a.tipo()), String.valueOf(a.status()),
                moeda(a.valorVariacao()), nvl(a.novaVigenciaFim() == null ? null : a.novaVigenciaFim().toString()),
                nvl(a.dataAssinatura() == null ? null : a.dataAssinatura().toString()),
                nvl(a.baseLegal()), nvl(a.justificativa())}).toList();
        linhasAditivos.forEach(l -> linhas.add(String.join("|", l)));
        r.tabela(new String[] {"Nº", "Tipo", "Situação", "Variação", "Nova vigência", "Assinatura", "Base legal", "Justificativa"},
                linhasAditivos, new float[] {0.6f, 1.2f, 1.2f, 1.5f, 1.4f, 1.4f, 2f, 4f}, Set.of(3), null);

        int n = 3;
        if (doContrato.isEmpty()) {
            r.secao(n++ + ". Processos vinculados").texto("Nenhum processo está vinculado a este contrato.");
        }
        for (Processo p : doContrato) {
            ProcessoDto.LinhaDoTempo l = processos.linhaDoTempo(p.getId());
            r.secao(n++ + ". Processo " + p.getNumero() + " — " + p.getAssunto()).ficha(identificacao(p, linhas));
            secaoTramitacao(r, "Tramitação do processo " + p.getNumero(), l, linhas);
            secaoAssinaturas(r, "Assinaturas do processo " + p.getNumero(), assinaturasDe(p.getId()), linhas);
        }
        List<AuditoriaLog> eventos = new ArrayList<>(auditoria.eventosDe("PROCESSO", doContrato.stream().map(Processo::getId).toList()));
        eventos.addAll(auditoria.eventosDe("CONTRATO", List.of(id)));
        eventos.sort(java.util.Comparator.comparing(AuditoriaLog::getDataHora));
        secaoAuditoria(r, n + ". Trilha de auditoria do SIG (contrato e processos)", eventos, linhas);
        fecho(r, "CONTRATO", id, linhas);
        return new ArquivoPdf("dossie-tce-contrato-" + seguro(c.numero() + "-" + c.ano()) + ".pdf", pdf.gerar(r));
    }

    // ------------------------------------------------------------------ blocos

    private List<String[]> identificacao(Processo p, List<String> linhas) {
        return List.of(
                par(linhas, "Número", p.getNumero()),
                par(linhas, "Tipo", p.getTipo()),
                par(linhas, "Assunto", p.getAssunto()),
                par(linhas, "Prioridade", p.getPrioridade().name()),
                par(linhas, "Status atual", p.getStatusAtual()),
                par(linhas, "Mesa atual", p.getMesaAtual()),
                par(linhas, "Valor envolvido", p.getValorEnvolvido() == null ? "—" : moeda(p.getValorEnvolvido())),
                par(linhas, "Versão do documento", String.valueOf(p.getVersaoDocumento())),
                par(linhas, "Hash do documento (SHA-256)", p.getHashDocumento() == null ? "—" : p.getHashDocumento().trim()),
                par(linhas, "Aberto em", dataHora(p.getCreatedAt())));
    }

    private void secaoTramitacao(Relatorio r, String titulo, ProcessoDto.LinhaDoTempo l, List<String> linhas) {
        List<String[]> rows = l.etapas().stream().map(e -> new String[] {
                dataHora(e.despachadoEm()), e.status() + " · " + e.mesa(), e.acao(), nvl(e.atorNome()),
                e.proximoStatus() + " · " + e.proximaMesa(), duracao(e.tempoNaMesaSegundos()), nvl(e.motivo())}).toList();
        rows.forEach(x -> linhas.add(String.join("|", x)));
        r.secao(titulo);
        if (rows.isEmpty()) {
            r.texto("O processo ainda não foi tramitado.");
        } else {
            r.tabela(CAB_TRAMITACAO, rows, LARG_TRAMITACAO, Set.of(), null);
        }
        var a = l.atual();
        String atual = "Situação em " + dataHora(clock.instant()) + ": " + a.status() + " · " + a.mesa() + ", na mesa desde "
                + dataHora(a.desde()) + (a.prazoFinal() == null ? "" : ", prazo " + dataHora(a.prazoFinal())
                + (a.atrasado() ? " (ATRASADO)" : "")) + ".";
        r.texto(atual);
    }

    private void secaoAssinaturas(Relatorio r, String titulo, List<Assinatura> assinaturas, List<String> linhas) {
        r.secao(titulo);
        if (assinaturas.isEmpty()) {
            r.texto("Nenhuma assinatura eletrônica registrada.");
            return;
        }
        List<String[]> rows = assinaturas.stream().map(a -> new String[] {
                dataHora(a.criadoEm()), a.loteId().toString().substring(0, 8), "v" + a.versao(), a.hash(), a.estado(),
                a.assinadoEm() == null ? "—" : dataHora(a.assinadoEm()), nvl(a.motivo())}).toList();
        rows.forEach(x -> linhas.add(String.join("|", x)));
        r.tabela(new String[] {"Enfileirada em", "Lote", "Versão", "Hash (SHA-256)", "Estado", "Assinada em", "Motivo da falha"},
                rows, new float[] {1.6f, 1f, 0.8f, 5f, 1.2f, 1.6f, 1.8f}, Set.of(), null);
    }

    private void secaoAuditoria(Relatorio r, String titulo, List<AuditoriaLog> eventos, List<String> linhas) {
        r.secao(titulo);
        if (eventos.isEmpty()) {
            r.texto("Nenhum evento registrado na trilha de auditoria.");
            return;
        }
        List<String[]> rows = eventos.stream().map(e -> new String[] {
                dataHora(e.getDataHora()), e.getAcao(), nvl(e.getUsuarioEmail()), nvl(e.getDetalhe())}).toList();
        rows.forEach(x -> linhas.add(String.join("|", x)));
        r.tabela(CAB_AUDITORIA, rows, LARG_AUDITORIA, Set.of(), null);
    }

    /** Quem emitiu, quando, e o codigo de integridade; registra a emissao na trilha. */
    private void fecho(Relatorio r, String entidade, UUID id, List<String> linhas) {
        UsuarioAutenticado u = usuarioAtual();
        String quem = u == null ? "sistema" : u.username();
        String codigo = sha256(String.join("\n", linhas));
        r.secao("Integridade e emissão")
                .ficha(List.of(
                        new String[] {"Emitido por", quem},
                        new String[] {"Emitido em", dataHora(clock.instant())},
                        new String[] {"Linhas de dado", String.valueOf(linhas.size())},
                        new String[] {"Código de integridade (SHA-256)", codigo}))
                .texto("O código é calculado sobre todo o conteúdo impresso nas seções acima. Reemitir o dossiê com os "
                        + "mesmos dados gera o mesmo código; qualquer alteração em um dado gera outro. Esta emissão foi "
                        + "registrada na trilha de auditoria do SIG.");
        auditoria.registrar(AuditoriaService.DOSSIE_TCE, entidade, id, "Dossiê TCE emitido · integridade " + codigo);
    }

    // ------------------------------------------------------------------ dados

    private List<Assinatura> assinaturasDe(UUID processoId) {
        return jdbc.query("""
                SELECT a.lote_id, a.versao_documento, a.hash_documento, a.estado, a.motivo, a.assinado_em, a.criado_em
                  FROM assinatura a WHERE a.processo_id = ? ORDER BY a.criado_em, a.id""",
                (rs, i) -> new Assinatura(rs.getObject("lote_id", UUID.class), rs.getInt("versao_documento"),
                        rs.getString("hash_documento").trim(), rs.getString("estado"), rs.getString("motivo"),
                        rs.getTimestamp("assinado_em") == null ? null : rs.getTimestamp("assinado_em").toInstant(),
                        rs.getTimestamp("criado_em").toInstant()),
                processoId);
    }

    // ------------------------------------------------------------------ util

    private static String[] par(List<String> linhas, String rotulo, String valor) {
        linhas.add(rotulo + "=" + valor);
        return new String[] {rotulo, valor};
    }

    private static String nvl(String s) {
        return s == null || s.isBlank() ? "—" : s;
    }

    private static String moeda(BigDecimal v) {
        return NumberFormat.getCurrencyInstance(PT_BR).format(v == null ? BigDecimal.ZERO : v).replace(' ', ' ');
    }

    private static String dataHora(Instant i) {
        return i == null ? "—" : DATA_HORA.format(i.atZone(BRASILIA));
    }

    private static String duracao(long segundos) {
        long dias = segundos / 86_400;
        long horas = (segundos % 86_400) / 3_600;
        long minutos = (segundos % 3_600) / 60;
        return dias > 0 ? dias + "d " + horas + "h" : horas > 0 ? horas + "h " + minutos + "min" : minutos + "min";
    }

    private static String seguro(String s) {
        return s.replaceAll("[^A-Za-z0-9._-]", "-");
    }

    private static String sha256(String texto) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(texto.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static UsuarioAutenticado usuarioAtual() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth instanceof JwtAuthenticationToken jwt ? UsuarioAutenticado.from(jwt.getToken()) : null;
    }
}
