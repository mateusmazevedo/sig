package br.com.aetos.sig.relatorio;

import br.com.aetos.sig.shared.tenant.TenantCatalogoRepository;
import br.com.aetos.sig.shared.tenant.TenantContext;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.ColumnText;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfPageEventHelper;
import com.lowagie.text.pdf.PdfWriter;
import br.com.aetos.sig.secretaria.Escopo;
import br.com.aetos.sig.secretaria.EscopoSecretaria;
import br.com.aetos.sig.secretaria.SecretariaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Motor de PDF do SIG: todo relatorio sai com o mesmo cabecalho corporativo (marca do SIG, nome da prefeitura e
 * data/hora da emissao) e rodape com a paginacao.
 *
 * Isolamento: o servico NAO consulta dados. Quem monta o {@link Relatorio} le tudo pelos services do modulo, que
 * ja rodam sob o tenant da requisicao (Hibernate @TenantId + RLS). O unico dado que este servico busca e o NOME do
 * municipio do proprio TenantContext, para o cabecalho. Assim nao existe caminho para um PDF carregar linha de
 * outro municipio.
 */
@Service
@RequiredArgsConstructor
public class RelatorioPdfService {

    private static final ZoneId BRASILIA = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter EMISSAO = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final Color AZUL = new Color(0x1e, 0x3a, 0x5f);
    private static final Color VERDE = new Color(0x34, 0xd3, 0x99);
    private static final Color LINHA = new Color(0xcb, 0xd5, 0xe1);
    private static final Color ZEBRA = new Color(0xf1, 0xf5, 0xf9);
    private static final Color TEXTO = new Color(0x0f, 0x17, 0x2a);
    private static final Color APOIO = new Color(0x47, 0x55, 0x69);

    private static final Font F_TITULO = new Font(Font.HELVETICA, 16, Font.BOLD, TEXTO);
    private static final Font F_SUBTITULO = new Font(Font.HELVETICA, 10, Font.NORMAL, APOIO);
    private static final Font F_SECAO = new Font(Font.HELVETICA, 11, Font.BOLD, AZUL);
    private static final Font F_TEXTO = new Font(Font.HELVETICA, 9, Font.NORMAL, TEXTO);
    private static final Font F_NEGRITO = new Font(Font.HELVETICA, 9, Font.BOLD, TEXTO);
    private static final Font F_CABECALHO = new Font(Font.HELVETICA, 8, Font.BOLD, Color.WHITE);
    private static final Font F_CELULA = new Font(Font.HELVETICA, 8, Font.NORMAL, TEXTO);
    private static final Font F_CELULA_B = new Font(Font.HELVETICA, 8, Font.BOLD, TEXTO);

    private final TenantCatalogoRepository tenants;
    private final Clock clock;
    private final EscopoSecretaria escopo;
    private final SecretariaRepository secretarias;

    // ------------------------------------------------------------------ modelo do relatorio

    public static Relatorio relatorio(String titulo, String subtitulo) {
        return new Relatorio(titulo, subtitulo);
    }

    /** Descricao do documento: o servico so a desenha. Blocos entram na ordem em que foram adicionados. */
    public static final class Relatorio {
        private final String titulo;
        private final String subtitulo;
        private boolean paisagem;
        private final List<Bloco> blocos = new ArrayList<>();

        private Relatorio(String titulo, String subtitulo) {
            this.titulo = titulo;
            this.subtitulo = subtitulo;
        }

        public Relatorio paisagem() {
            this.paisagem = true;
            return this;
        }

        public Relatorio secao(String texto) {
            blocos.add(new Secao(texto));
            return this;
        }

        public Relatorio texto(String texto) {
            blocos.add(new Texto(texto));
            return this;
        }

        /** Pares rotulo/valor (ficha de um registro). */
        public Relatorio ficha(List<String[]> pares) {
            blocos.add(new Ficha(pares));
            return this;
        }

        /**
         * @param larguras pesos relativos das colunas
         * @param direita  indices das colunas alinhadas a direita (numeros e valores)
         * @param total    linha de total (negrito) ou null
         */
        public Relatorio tabela(String[] cabecalho, List<String[]> linhas, float[] larguras, Set<Integer> direita,
                                String[] total) {
            blocos.add(new Tabela(cabecalho, linhas, larguras, direita, total));
            return this;
        }
    }

    private sealed interface Bloco permits Secao, Texto, Ficha, Tabela {}

    private record Secao(String texto) implements Bloco {}

    private record Texto(String texto) implements Bloco {}

    private record Ficha(List<String[]> pares) implements Bloco {}

    private record Tabela(String[] cabecalho, List<String[]> linhas, float[] larguras, Set<Integer> direita,
                          String[] total) implements Bloco {}

    // ------------------------------------------------------------------ renderizacao

    /** Gera o PDF do relatorio para o municipio do TenantContext atual. */
    public byte[] gerar(Relatorio r) {
        String municipio = tenants.porId(TenantContext.require()).map(t -> t.nome()).orElse("Município");
        String secretaria = secretariaDoCabecalho();
        String emissao = EMISSAO.format(clock.instant().atZone(BRASILIA));

        Rectangle pagina = r.paisagem ? PageSize.A4.rotate() : PageSize.A4;
        Document doc = new Document(pagina, 36, 36, 96, 48);
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        try {
            PdfWriter escritor = PdfWriter.getInstance(doc, saida);
            escritor.setPageEvent(new Moldura(municipio, secretaria, emissao));
            doc.addTitle(r.titulo);
            doc.addAuthor("SIG");
            doc.addCreator("SIG - Sistema Integrado de Gestão");
            doc.open();

            doc.add(new Paragraph(r.titulo, F_TITULO));
            if (r.subtitulo != null && !r.subtitulo.isBlank()) {
                Paragraph sub = new Paragraph(r.subtitulo, F_SUBTITULO);
                sub.setSpacingAfter(8);
                doc.add(sub);
            }
            for (Bloco b : r.blocos) {
                desenhar(doc, b);
            }
            doc.close();
        } catch (DocumentException e) {
            throw new IllegalStateException("Falha ao gerar o PDF", e);
        }
        return saida.toByteArray();
    }

    /**
     * Escopo do relatorio, para o cabecalho: o nome da secretaria de quem so ve a propria, ou "Todas as secretarias".
     * O conteudo ja vem filtrado pelos services; isto so informa de quem e o recorte.
     */
    private String secretariaDoCabecalho() {
        Escopo e = escopo.atual();
        if (!e.restrito()) {
            return "Todas as secretarias";
        }
        if (e.secretariaId() == null) {
            return "Sem secretaria atribuída";
        }
        return secretarias.findById(e.secretariaId()).map(x -> x.getNome()).orElse("Secretaria não encontrada");
    }

    private static void desenhar(Document doc, Bloco bloco) throws DocumentException {
        switch (bloco) {
            case Secao s -> {
                Paragraph p = new Paragraph(limpar(s.texto()), F_SECAO);
                p.setSpacingBefore(12);
                p.setSpacingAfter(4);
                doc.add(p);
            }
            case Texto t -> {
                Paragraph p = new Paragraph(limpar(t.texto()), F_TEXTO);
                p.setSpacingAfter(4);
                doc.add(p);
            }
            case Ficha f -> {
                PdfPTable tabela = new PdfPTable(new float[] {1f, 2.4f});
                tabela.setWidthPercentage(100);
                for (String[] par : f.pares()) {
                    tabela.addCell(celula(par[0], F_NEGRITO, Element.ALIGN_LEFT, null));
                    tabela.addCell(celula(par[1], F_TEXTO, Element.ALIGN_LEFT, null));
                }
                doc.add(tabela);
            }
            case Tabela t -> doc.add(tabela(t));
        }
    }

    private static PdfPTable tabela(Tabela t) {
        PdfPTable tabela = new PdfPTable(t.larguras());
        tabela.setWidthPercentage(100);
        tabela.setHeaderRows(1);
        for (int i = 0; i < t.cabecalho().length; i++) {
            PdfPCell c = celula(t.cabecalho()[i], F_CABECALHO, t.direita().contains(i) ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT, AZUL);
            tabela.addCell(c);
        }
        int n = 0;
        for (String[] linha : t.linhas()) {
            Color fundo = n++ % 2 == 1 ? ZEBRA : null;
            for (int i = 0; i < linha.length; i++) {
                tabela.addCell(celula(linha[i], F_CELULA, t.direita().contains(i) ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT, fundo));
            }
        }
        if (t.total() != null) {
            for (int i = 0; i < t.total().length; i++) {
                PdfPCell c = celula(t.total()[i], F_CELULA_B, t.direita().contains(i) ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT, new Color(0xe2, 0xe8, 0xf0));
                tabela.addCell(c);
            }
        }
        return tabela;
    }

    private static PdfPCell celula(String texto, Font fonte, int alinhamento, Color fundo) {
        PdfPCell c = new PdfPCell(new Phrase(limpar(texto), fonte));
        c.setHorizontalAlignment(alinhamento);
        c.setPadding(4);
        c.setBorderColor(LINHA);
        c.setBorderWidth(0.5f);
        if (fundo != null) {
            c.setBackgroundColor(fundo);
        }
        return c;
    }

    private static String limpar(String s) {
        return s == null || s.isBlank() ? "-" : s;
    }

    /** Cabecalho (marca, SIG, separador, prefeitura, emissao) e rodape de TODAS as paginas. */
    private static final class Moldura extends PdfPageEventHelper {
        private final String municipio;
        private final String secretaria;
        private final String emissao;

        Moldura(String municipio, String secretaria, String emissao) {
            this.secretaria = secretaria;
            this.municipio = municipio;
            this.emissao = emissao;
        }

        @Override
        public void onEndPage(PdfWriter writer, Document doc) {
            Rectangle p = doc.getPageSize();
            PdfContentByte cb = writer.getDirectContent();
            float esquerda = doc.leftMargin();
            float direita = p.getWidth() - doc.rightMargin();
            float topo = p.getHeight() - 30;

            // marca: o "S" estrutural (tres barras) sobre o azul do SIG
            float x = esquerda;
            float y = topo - 24;
            cb.saveState();
            cb.setColorFill(AZUL);
            cb.roundRectangle(x, y, 24, 24, 5);
            cb.fill();
            cb.setColorFill(Color.WHITE);
            cb.rectangle(x + 5, y + 15, 14, 3.5f);
            cb.fill();
            cb.setColorFill(VERDE);
            cb.rectangle(x + 5, y + 10.25f, 14, 3.5f);
            cb.fill();
            cb.setColorFill(Color.WHITE);
            cb.rectangle(x + 5, y + 5.5f, 14, 3.5f);
            cb.fill();
            cb.restoreState();

            Font sig = new Font(Font.HELVETICA, 15, Font.BOLD, AZUL);
            ColumnText.showTextAligned(cb, Element.ALIGN_LEFT, new Phrase("SIG", sig), x + 31, y + 6.5f, 0);

            float separador = x + 31 + 24;
            cb.saveState();
            cb.setColorStroke(LINHA);
            cb.setLineWidth(1f);
            cb.moveTo(separador, y + 2);
            cb.lineTo(separador, y + 22);
            cb.stroke();
            cb.restoreState();

            Font nome = new Font(Font.HELVETICA, 11, Font.BOLD, TEXTO);
            ColumnText.showTextAligned(cb, Element.ALIGN_LEFT, new Phrase(municipio, nome), separador + 8, y + 7, 0);
            Font sec = new Font(Font.HELVETICA, 8, Font.NORMAL, APOIO);
            ColumnText.showTextAligned(cb, Element.ALIGN_LEFT, new Phrase("Secretaria: " + secretaria, sec), separador + 8, y - 6, 0);
            Font data = new Font(Font.HELVETICA, 8, Font.NORMAL, APOIO);
            ColumnText.showTextAligned(cb, Element.ALIGN_RIGHT, new Phrase("Emitido em " + emissao, data), direita, y + 8, 0);

            cb.saveState();
            cb.setColorStroke(LINHA);
            cb.setLineWidth(0.8f);
            cb.moveTo(esquerda, y - 14);
            cb.lineTo(direita, y - 14);
            cb.stroke();
            cb.moveTo(esquerda, 38);
            cb.lineTo(direita, 38);
            cb.stroke();
            cb.restoreState();

            Font rodape = new Font(Font.HELVETICA, 7, Font.NORMAL, APOIO);
            ColumnText.showTextAligned(cb, Element.ALIGN_LEFT,
                    new Phrase("Documento gerado pelo SIG para " + municipio + ". Dados sujeitos à conferência no sistema.", rodape),
                    esquerda, 28, 0);
            ColumnText.showTextAligned(cb, Element.ALIGN_RIGHT,
                    new Phrase("Página " + writer.getPageNumber(), rodape), direita, 28, 0);
        }
    }
}
