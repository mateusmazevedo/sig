package br.com.aetos.sig.relatorio;

import br.com.aetos.sig.contrato.ComprovanteDto;
import br.com.aetos.sig.contrato.ComprovanteService;
import br.com.aetos.sig.contrato.Contrato;
import br.com.aetos.sig.contrato.ContratoDto;
import br.com.aetos.sig.contrato.ContratoService;
import br.com.aetos.sig.fiscal.FiscalDto;
import br.com.aetos.sig.fiscal.FiscalService;
import br.com.aetos.sig.processo.ProcessoDto;
import br.com.aetos.sig.processo.ProcessoService;
import br.com.aetos.sig.relatorio.RelatorioPdfService.Relatorio;
import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Monta o conteudo de cada relatorio em PDF. Todo dado vem dos services dos modulos (que rodam sob o tenant da
 * requisicao: filtro do Hibernate + RLS) e as autorizacoes por registro (ex.: empresa terceirizada so ve os proprios
 * comprovantes) sao as mesmas das rotas JSON. Nada aqui consulta o banco por conta propria.
 * A transacao e readOnly e unica, para o relatorio sair de uma leitura consistente.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RelatoriosService {

    /** Teto de linhas de um relatorio de contratos; acima disso o PDF avisa que esta truncado. */
    static final int LIMITE_CONTRATOS = 2000;

    private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");
    private static final ZoneId BRASILIA = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final RelatorioPdfService pdf;
    private final FiscalService fiscal;
    private final ContratoService contratos;
    private final ComprovanteService comprovantes;
    private final ProcessoService processos;
    private final br.com.aetos.sig.executivo.ProjecaoFiscalService projecao;

    // ------------------------------------------------------------------ folha de pagamento

    public ArquivoPdf folha(YearMonth competencia) {
        FiscalDto.Folha f = fiscal.folha(competencia);
        String comp = mesAno(f.competencia());

        BigDecimal bruto = soma(f.secretarias().stream().map(FiscalDto.FolhaUnidade::bruto).toList());
        BigDecimal encargos = soma(f.secretarias().stream().map(FiscalDto.FolhaUnidade::encargos).toList());
        BigDecimal liquido = soma(f.secretarias().stream().map(FiscalDto.FolhaUnidade::liquido).toList());
        int servidores = f.secretarias().stream().mapToInt(FiscalDto.FolhaUnidade::servidores).sum();

        Relatorio r = RelatorioPdfService.relatorio("Folha de Pagamento", "Competência " + comp + " · dados agregados, sem identificação de servidores")
                .secao("Resumo da competência")
                .ficha(List.of(
                        new String[] {"Servidores na folha", numero(servidores)},
                        new String[] {"Folha bruta", moeda(bruto)},
                        new String[] {"Encargos patronais", moeda(encargos)},
                        new String[] {"Folha líquida", moeda(liquido)}));
        if (f.pessoal() != null) {
            FiscalDto.Pessoal p = f.pessoal();
            r.ficha(List.of(
                    new String[] {"Pessoal / RCL (12 meses)", pct(p.percentual()) + " (apuração de " + mesAno(p.competenciaLrf()) + ")"},
                    new String[] {"Limite legal · alerta · prudencial", pct(p.limitePct()) + " · " + pct(p.alertaPct()) + " · " + pct(p.prudencialPct())}));
        }

        if (!f.vinculos().isEmpty()) {
            int totalVinculos = f.vinculos().stream().mapToInt(FiscalDto.FolhaVinculo::servidores).sum();
            BigDecimal brutoVinculos = soma(f.vinculos().stream().map(FiscalDto.FolhaVinculo::bruto).toList());
            r.secao("Folha por vínculo (efetivos, comissionados, contratados e inativos)")
                    .tabela(new String[] {"Vínculo", "Servidores", "% do quadro", "Bruto", "Média por servidor"},
                            f.vinculos().stream().map(v -> new String[] {v.vinculo(), numero(v.servidores()),
                                    pct(percentual(v.servidores(), totalVinculos)), moeda(v.bruto()),
                                    moeda(dividir(v.bruto(), v.servidores()))}).toList(),
                            new float[] {3f, 1.2f, 1.2f, 1.8f, 1.8f}, Set.of(1, 2, 3, 4),
                            new String[] {"Total", numero(totalVinculos), pct(BigDecimal.valueOf(100)), moeda(brutoVinculos),
                                    moeda(dividir(brutoVinculos, totalVinculos))});
        }

        r.secao("Folha por secretaria")
                .tabela(new String[] {"Secretaria", "Servidores", "Bruto", "Encargos", "Líquido", "Var. mês anterior"},
                        f.secretarias().stream().map(s -> new String[] {s.secretaria(), numero(s.servidores()),
                                moeda(s.bruto()), moeda(s.encargos()), moeda(s.liquido()),
                                variacao(s.bruto(), s.brutoMesAnterior())}).toList(),
                        new float[] {3f, 1.2f, 1.8f, 1.8f, 1.8f, 1.5f}, Set.of(1, 2, 3, 4, 5),
                        new String[] {"Total", numero(servidores), moeda(bruto), moeda(encargos), moeda(liquido), ""});

        return new ArquivoPdf("folha-de-pagamento-" + f.competencia().toString().substring(0, 7) + ".pdf",
                pdf.gerar(r.paisagem()));
    }

    // ------------------------------------------------------------------ contratos

    public ArquivoPdf contratos(Contrato.Status status, String secretaria) {
        var pagina = contratos.listar(status, secretaria,
                PageRequest.of(0, LIMITE_CONTRATOS, Sort.by("vigenciaFimAtual")));
        List<ContratoDto.Resposta> lista = pagina.conteudo();
        BigDecimal total = soma(lista.stream().map(ContratoDto.Resposta::valorAtual).toList());

        String filtro = (status == null ? "todas as situações" : "situação " + status)
                + (secretaria == null || secretaria.isBlank() ? "" : " · secretaria " + secretaria);
        Relatorio r = RelatorioPdfService.relatorio("Relação de Contratos", filtro + " · ordenados pelo fim da vigência")
                .paisagem()
                .tabela(new String[] {"Contrato", "Objeto", "Secretaria", "Fornecedor", "Valor atual", "Fim da vigência", "Dias", "Situação"},
                        lista.stream().map(c -> new String[] {c.numero() + "/" + c.ano(), cortar(c.objeto(), 95),
                                c.secretariaNome(), c.fornecedorRazaoSocial(), moeda(c.valorAtual()),
                                c.vigenciaFimAtual().format(DATA), String.valueOf(c.diasParaVencimento()), c.status().name()}).toList(),
                        new float[] {1.1f, 3.6f, 2f, 2.2f, 1.6f, 1.3f, 0.7f, 1.2f}, Set.of(4, 6),
                        new String[] {lista.size() + " contrato(s)", "", "", "", moeda(total), "", "", ""});
        if (pagina.total() > lista.size()) {
            r.texto("Atenção: o relatório mostra os " + lista.size() + " primeiros de " + pagina.total()
                    + " contratos. Use o filtro de situação ou de secretaria para ver o restante.");
        }
        return new ArquivoPdf("contratos.pdf", pdf.gerar(r));
    }

    // ------------------------------------------------------------------ comprovante

    public ArquivoPdf comprovante(UUID id, UsuarioAutenticado usuario) {
        ComprovanteDto.Detalhe d = comprovantes.detalhar(id, usuario);
        ComprovanteDto.Resposta k = d.comprovante();
        Relatorio r = RelatorioPdfService.relatorio("Comprovante de Regularidade Trabalhista",
                        k.tipo() + " · competência " + k.competencia().getMonthValue() + "/" + k.competencia().getYear())
                .secao("Contrato")
                .ficha(List.of(
                        new String[] {"Contrato", d.contratoNumero() + "/" + d.contratoAno()},
                        new String[] {"Objeto", d.contratoObjeto()},
                        new String[] {"Fornecedor", d.fornecedorRazaoSocial()},
                        new String[] {"CNPJ", d.fornecedorCnpj()}))
                .secao("Documento")
                .ficha(List.of(
                        new String[] {"Situação", k.status().name()},
                        new String[] {"Número do documento", k.numeroDocumento()},
                        new String[] {"Valor recolhido", k.valorRecolhido() == null ? "-" : moeda(k.valorRecolhido())},
                        new String[] {"Colaboradores", k.qtdColaboradores() == null ? "-" : String.valueOf(k.qtdColaboradores())},
                        new String[] {"Arquivo", k.arquivoNome()},
                        new String[] {"Hash SHA-256 do arquivo", k.arquivoHashSha256()}))
                .secao("Tramitação")
                .ficha(List.of(
                        new String[] {"Enviado em", dataHora(k.enviadoEm())},
                        new String[] {"Enviado por", k.enviadoPor()},
                        new String[] {"Validado em", dataHora(k.validadoEm())},
                        new String[] {"Validado por", k.validadoPor()},
                        new String[] {"Motivo da rejeição", k.motivoRejeicao()}));
        return new ArquivoPdf("comprovante-" + k.id() + ".pdf", pdf.gerar(r));
    }

    // ------------------------------------------------------------------ processo

    public ArquivoPdf processo(UUID id) {
        ProcessoDto.LinhaDoTempo l = processos.linhaDoTempo(id);
        ProcessoDto.Resumo p = l.processo();
        Relatorio r = RelatorioPdfService.relatorio("Processo " + p.numero(), p.assunto())
                .paisagem()
                .secao("Situação atual")
                .ficha(List.of(
                        new String[] {"Tipo", p.tipo()},
                        new String[] {"Prioridade", p.prioridade()},
                        new String[] {"Status atual", p.statusAtual()},
                        new String[] {"Mesa atual", p.mesaAtual()},
                        new String[] {"Na mesa desde", dataHora(l.atual().desde())},
                        new String[] {"Prazo final", dataHora(l.atual().prazoFinal())
                                + (l.atual().atrasado() ? " (ATRASADO)" : "")}))
                .secao("Histórico de despachos (mais antigo primeiro)")
                .tabela(new String[] {"Data", "De (mesa)", "Ação", "Por", "Para (mesa)", "Tempo na mesa", "Motivo"},
                        l.etapas().stream().map(e -> new String[] {dataHora(e.despachadoEm()), e.mesa(), e.acao(),
                                e.atorNome(), e.proximaMesa(), duracao(e.tempoNaMesaSegundos()), e.motivo()}).toList(),
                        new float[] {1.6f, 1.8f, 1.4f, 2f, 1.8f, 1.4f, 3f}, Set.of(), null);
        return new ArquivoPdf("processo-" + p.numero().replaceAll("[^A-Za-z0-9._-]", "-") + ".pdf", pdf.gerar(r));
    }

    // ------------------------------------------------------------------ briefing executivo

    /**
     * "Pacote do Prefeito": uma leitura de mesa de reuniao com os riscos primeiro (LRF, minimos, contratos) e depois
     * arrecadacao e execucao. Cada bloco e opcional: municipio sem apuracao, sem arrecadacao etc. recebe uma nota no
     * lugar do bloco, nao um erro. Sem transacao propria (NOT_SUPPORTED): cada service le na sua, e um "nao ha dados"
     * capturado aqui nao contamina a leitura seguinte com rollback-only.
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public ArquivoPdf briefing() {
        var proj = projecao.projetar();
        var radar = contratos.radar();
        FiscalDto.Arrecadacao arrec = lerOuNulo(() -> fiscal.arrecadacao(null));
        FiscalDto.ExecucaoOrcamentaria exec = lerOuNulo(() -> fiscal.execucao(null));

        LocalDate ref = exec != null ? exec.competencia() : arrec != null ? arrec.competencia() : proj.referencia();
        Relatorio r = RelatorioPdfService.relatorio("Briefing Executivo do Mês",
                "Referência " + mesAno(ref) + " · riscos e decisões primeiro, números depois");

        // ---- 1. riscos
        r.secao("1. O que exige atenção");
        List<String[]> riscos = new java.util.ArrayList<>();
        if (proj.pessoal() != null) {
            var p = proj.pessoal();
            riscos.add(new String[] {"Despesa com pessoal (LRF)", rotulo(p.risco()),
                    pct(p.percentualAtual()) + " da RCL. " + p.mensagem()});
        }
        proj.minimos().forEach(m -> riscos.add(new String[] {"Mínimo: " + m.area(), rotulo(m.risco()), m.mensagem()}));
        var rs = radar.resumo();
        riscos.add(new String[] {"Contratos", rs.vencidos() + rs.ate30Dias() > 0 || rs.aditivosNoLimite() > 0 ? "ATENÇÃO" : "OK",
                numero(rs.ate30Dias()) + " vencem em até 30 dias, " + numero(rs.ate90Dias()) + " em até 90; " + numero(rs.vencidos())
                        + " com vigência vencida; " + numero(rs.aditivosNoLimite()) + " com aditivos perto do limite legal; "
                        + numero(rs.semFiscal()) + " sem fiscal designado."});
        r.tabela(new String[] {"Indicador", "Situação", "Leitura"}, riscos, new float[] {2.2f, 1.1f, 6f}, Set.of(), null);
        if (proj.baseEstimada()) {
            r.texto("Os valores a aplicar nos mínimos constitucionais usam como base a soma das previsões anuais de receita "
                    + "carregadas no SIG: é uma estimativa para dimensionar o esforço, não a base legal do cálculo.");
        }

        // ---- 2. contratos
        if (!radar.itens().isEmpty()) {
            r.secao("2. Radar de contratos (mais urgentes)");
            List<ContratoDto.RadarItem> top = radar.itens().stream().limit(12).toList();
            r.tabela(new String[] {"Contrato", "Secretaria", "Fornecedor", "Valor atual", "Fim", "Prioridade", "Motivos"},
                    top.stream().map(i -> new String[] {i.numero() + "/" + i.ano(), i.secretariaNome(), cortar(i.fornecedor(), 32),
                            moeda(i.valorAtual()), i.vigenciaFim().format(DATA), i.prioridade().name(), String.join("; ", i.motivos())}).toList(),
                    new float[] {1.1f, 2f, 2.3f, 1.6f, 1.3f, 1.2f, 4f}, Set.of(3), null);
            if (radar.itens().size() > top.size() || radar.truncado()) {
                r.texto("Mostrando " + top.size() + " de " + radar.resumo().total() + " contratos no radar. A lista completa está em Contratos.");
            }
        }

        // ---- 3. arrecadacao e caixa
        r.secao("3. Arrecadação e caixa");
        if (arrec == null) {
            r.texto("Ainda não há dados de arrecadação carregados.");
        } else {
            BigDecimal meta = soma(arrec.receitas().stream().map(FiscalDto.Receita::metaMes).toList());
            BigDecimal arrecadado = soma(arrec.receitas().stream().map(FiscalDto.Receita::arrecadadoMes).toList());
            BigDecimal acumulado = soma(arrec.receitas().stream().map(FiscalDto.Receita::acumulado).toList());
            BigDecimal anterior = soma(arrec.receitas().stream().map(FiscalDto.Receita::acumuladoAnoAnterior).toList());
            BigDecimal livre = soma(arrec.caixa().stream().filter(c -> !c.vinculado()).map(FiscalDto.Caixa::saldo).toList());
            BigDecimal vinculado = soma(arrec.caixa().stream().filter(FiscalDto.Caixa::vinculado).map(FiscalDto.Caixa::saldo).toList());
            r.ficha(List.of(
                    new String[] {"Arrecadado no mês", moeda(arrecadado) + " (" + pct(percentual(arrecadado, meta)) + " da meta de " + moeda(meta) + ")"},
                    new String[] {"Acumulado no ano", moeda(acumulado) + " · " + variacao(acumulado, anterior) + " sobre o ano anterior"},
                    new String[] {"Caixa livre · vinculado", moeda(livre) + " · " + moeda(vinculado)},
                    new String[] {"Obrigações a pagar", moeda(arrec.obrigacoesAPagar()) + (arrec.obrigacoesAPagar().signum() > 0 && livre.signum() >= 0
                            ? " (caixa livre cobre " + pct(percentual(livre, arrec.obrigacoesAPagar())) + ")" : "")}));
            r.tabela(new String[] {"Fonte de receita", "Meta do mês", "Arrecadado", "% da meta", "Acumulado", "Var. ano anterior"},
                    arrec.receitas().stream().map(x -> new String[] {x.fonte(), moeda(x.metaMes()), moeda(x.arrecadadoMes()),
                            pct(percentual(x.arrecadadoMes(), x.metaMes())), moeda(x.acumulado()), variacao(x.acumulado(), x.acumuladoAnoAnterior())}).toList(),
                    new float[] {3f, 1.8f, 1.8f, 1.1f, 1.8f, 1.4f}, Set.of(1, 2, 3, 4, 5), null);
        }

        // ---- 4. execucao
        r.secao("4. Execução orçamentária");
        if (exec == null) {
            r.texto("Ainda não há dados de execução orçamentária carregados.");
        } else {
            BigDecimal dot = soma(exec.secretarias().stream().map(FiscalDto.Execucao::dotacaoAtualizada).toList());
            BigDecimal emp = soma(exec.secretarias().stream().map(FiscalDto.Execucao::empenhado).toList());
            BigDecimal liq = soma(exec.secretarias().stream().map(FiscalDto.Execucao::liquidado).toList());
            BigDecimal pago = soma(exec.secretarias().stream().map(FiscalDto.Execucao::pago).toList());
            r.ficha(List.of(
                    new String[] {"Dotação atualizada", moeda(dot)},
                    new String[] {"Empenhado · liquidado · pago", moeda(emp) + " · " + moeda(liq) + " · " + moeda(pago)},
                    new String[] {"Empenhado sobre a dotação", pct(percentual(emp, dot))}));
            r.tabela(new String[] {"Secretaria", "Dotação", "Empenhado", "% empenhado", "Liquidado", "Pago"},
                    exec.secretarias().stream().map(x -> new String[] {x.secretaria(), moeda(x.dotacaoAtualizada()), moeda(x.empenhado()),
                            pct(percentual(x.empenhado(), x.dotacaoAtualizada())), moeda(x.liquidado()), moeda(x.pago())}).toList(),
                    new float[] {3f, 1.8f, 1.8f, 1.2f, 1.8f, 1.8f}, Set.of(1, 2, 3, 4, 5),
                    new String[] {"Total", moeda(dot), moeda(emp), pct(percentual(emp, dot)), moeda(liq), moeda(pago)});
            if (!exec.minimos().isEmpty()) {
                r.secao("Mínimos constitucionais");
                r.tabela(new String[] {"Área", "Fundamento", "Mínimo", "Aplicado"},
                        exec.minimos().stream().map(m -> new String[] {m.area(), m.fundamento(), pct(m.minimoPct()), pct(m.aplicadoPct())}).toList(),
                        new float[] {4f, 2.5f, 1f, 1f}, Set.of(2, 3), null);
            }
        }
        return new ArquivoPdf("briefing-executivo-" + ref.toString().substring(0, 7) + ".pdf", pdf.gerar(r.paisagem()));
    }

    private static <T> T lerOuNulo(java.util.function.Supplier<T> leitura) {
        try {
            return leitura.get();
        } catch (br.com.aetos.sig.shared.error.RecursoNaoEncontradoException e) {
            return null;
        }
    }

    private static String rotulo(br.com.aetos.sig.executivo.ProjecaoFiscalDto.Risco risco) {
        return switch (risco) {
            case CRITICO -> "CRÍTICO";
            case ATENCAO -> "ATENÇÃO";
            case SEGURO -> "OK";
        };
    }

    // ------------------------------------------------------------------ formatacao

    private static String moeda(BigDecimal v) {
        return NumberFormat.getCurrencyInstance(PT_BR).format(v == null ? BigDecimal.ZERO : v).replace(' ', ' ');
    }

    private static String numero(long v) {
        return NumberFormat.getIntegerInstance(PT_BR).format(v);
    }

    private static String pct(BigDecimal v) {
        NumberFormat nf = NumberFormat.getNumberInstance(PT_BR);
        nf.setMinimumFractionDigits(1);
        nf.setMaximumFractionDigits(1);
        return nf.format(v) + "%";
    }

    private static BigDecimal percentual(long parte, long todo) {
        return todo == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(parte * 100.0 / todo);
    }

    private static BigDecimal percentual(BigDecimal parte, BigDecimal todo) {
        return todo == null || todo.signum() == 0 ? BigDecimal.ZERO
                : parte.multiply(BigDecimal.valueOf(100)).divide(todo, 2, java.math.RoundingMode.HALF_UP);
    }

    private static BigDecimal dividir(BigDecimal valor, long por) {
        return por == 0 ? BigDecimal.ZERO : valor.divide(BigDecimal.valueOf(por), 2, java.math.RoundingMode.HALF_UP);
    }

    private static String variacao(BigDecimal atual, BigDecimal anterior) {
        if (anterior == null || anterior.signum() <= 0) {
            return "-";
        }
        BigDecimal v = atual.divide(anterior, 6, java.math.RoundingMode.HALF_UP).subtract(BigDecimal.ONE)
                .multiply(BigDecimal.valueOf(100));
        return (v.signum() >= 0 ? "+" : "") + pct(v);
    }

    private static BigDecimal soma(List<BigDecimal> valores) {
        return valores.stream().filter(java.util.Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static String mesAno(LocalDate d) {
        return String.format("%02d/%d", d.getMonthValue(), d.getYear());
    }

    private static String dataHora(Instant i) {
        return i == null ? null : DATA_HORA.format(i.atZone(BRASILIA));
    }

    private static String cortar(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    private static String duracao(long segundos) {
        long dias = segundos / 86_400;
        long horas = (segundos % 86_400) / 3_600;
        long minutos = (segundos % 3_600) / 60;
        return dias > 0 ? dias + "d " + horas + "h" : horas > 0 ? horas + "h " + minutos + "min" : minutos + "min";
    }
}
