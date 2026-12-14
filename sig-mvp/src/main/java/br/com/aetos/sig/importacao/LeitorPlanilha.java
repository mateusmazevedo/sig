package br.com.aetos.sig.importacao;

import br.com.aetos.sig.shared.error.RegraNegocioException;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Le .xlsx (Apache POI) e .csv (commons-csv) para uma estrutura unica: cabecalho normalizado + linhas de texto.
 * Nao interpreta nada de negocio; so converte. Limites aqui protegem o servidor (tamanho e numero de linhas).
 */
public final class LeitorPlanilha {

    public static final int MAX_LINHAS = 5_000;

    public record Linha(int numero, Map<String, String> valores) {}

    public record Planilha(List<String> cabecalho, List<Linha> linhas) {}

    private LeitorPlanilha() {}

    public static Planilha ler(String nomeArquivo, byte[] bytes) {
        String nome = nomeArquivo == null ? "" : nomeArquivo.toLowerCase(Locale.ROOT);
        if (nome.endsWith(".xlsx")) {
            return lerXlsx(bytes);
        }
        if (nome.endsWith(".csv")) {
            return lerCsv(bytes);
        }
        throw RegraNegocioException.of("ARQUIVO_NAO_SUPORTADO", "Envie uma planilha .xlsx ou .csv");
    }

    /** Cabecalho comparavel: sem acento, minusculo, e tudo que nao e letra ou numero vira "_". */
    public static String normalizar(String texto) {
        String semAcento = Normalizer.normalize(texto == null ? "" : texto, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return semAcento.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
    }

    // ------------------------------------------------------------------ xlsx

    private static Planilha lerXlsx(byte[] bytes) {
        if (bytes.length < 4 || bytes[0] != 'P' || bytes[1] != 'K') {
            throw RegraNegocioException.of("ARQUIVO_INVALIDO", "O arquivo não é uma planilha .xlsx válida");
        }
        try (XSSFWorkbook pasta = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            if (pasta.getNumberOfSheets() == 0) {
                throw RegraNegocioException.of("PLANILHA_VAZIA", "A planilha não tem nenhuma aba");
            }
            Sheet aba = pasta.getSheetAt(0);
            List<String> cabecalho = null;
            List<Linha> linhas = new ArrayList<>();
            for (Row row : aba) {
                int ultima = row.getLastCellNum();
                if (ultima <= 0) {
                    continue;
                }
                List<String> celulas = new ArrayList<>();
                for (int c = 0; c < ultima; c++) {
                    celulas.add(textoDaCelula(row.getCell(c)));
                }
                if (celulas.stream().allMatch(String::isEmpty)) {
                    continue;                       // linha em branco
                }
                if (cabecalho == null) {
                    cabecalho = celulas.stream().map(LeitorPlanilha::normalizar).toList();
                    continue;
                }
                linhas.add(new Linha(row.getRowNum() + 1, valores(cabecalho, celulas)));
                if (linhas.size() > MAX_LINHAS) {
                    throw excessoDeLinhas();
                }
            }
            return semCabecalho(cabecalho, linhas);
        } catch (IOException | RuntimeException e) {
            if (e instanceof RegraNegocioException regra) {
                throw regra;
            }
            throw RegraNegocioException.of("ARQUIVO_INVALIDO", "Não foi possível ler a planilha .xlsx (arquivo corrompido ou protegido)");
        }
    }

    private static String textoDaCelula(Cell celula) {
        if (celula == null) {
            return "";
        }
        CellType tipo = celula.getCellType() == CellType.FORMULA ? celula.getCachedFormulaResultType() : celula.getCellType();
        return switch (tipo) {
            case NUMERIC -> DateUtil.isCellDateFormatted(celula)
                    ? celula.getLocalDateTimeCellValue().toLocalDate().toString()
                    : BigDecimal.valueOf(celula.getNumericCellValue()).stripTrailingZeros().toPlainString();
            case STRING -> celula.getStringCellValue().trim();
            case BOOLEAN -> String.valueOf(celula.getBooleanCellValue());
            default -> "";
        };
    }

    // ------------------------------------------------------------------ csv

    private static Planilha lerCsv(byte[] bytes) {
        String texto = decodificar(bytes);
        if (!texto.isEmpty() && texto.charAt(0) == '﻿') {
            texto = texto.substring(1);
        }
        char separador = separador(texto);
        CSVFormat formato = CSVFormat.DEFAULT.builder().setDelimiter(separador).setTrim(true).setIgnoreEmptyLines(true).build();
        try (CSVParser parser = CSVParser.parse(texto, formato)) {
            List<String> cabecalho = null;
            List<Linha> linhas = new ArrayList<>();
            for (CSVRecord registro : parser) {
                List<String> celulas = registro.toList().stream().map(String::trim).toList();
                if (celulas.stream().allMatch(String::isEmpty)) {
                    continue;
                }
                if (cabecalho == null) {
                    cabecalho = celulas.stream().map(LeitorPlanilha::normalizar).toList();
                    continue;
                }
                linhas.add(new Linha((int) registro.getRecordNumber(), valores(cabecalho, celulas)));
                if (linhas.size() > MAX_LINHAS) {
                    throw excessoDeLinhas();
                }
            }
            return semCabecalho(cabecalho, linhas);
        } catch (IOException | IllegalArgumentException e) {
            throw RegraNegocioException.of("ARQUIVO_INVALIDO", "Não foi possível ler o arquivo .csv");
        }
    }

    /** UTF-8 estrito; se nao for UTF-8 valido, assume Windows-1252 (o que o Excel brasileiro grava em "CSV"). */
    private static String decodificar(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, Charset.forName("windows-1252"));
        }
    }

    /** Excel em portugues grava ";" ; o padrao internacional e ",". Vence o que mais aparece na primeira linha. */
    private static char separador(String texto) {
        int fim = texto.indexOf('\n');
        String primeira = fim < 0 ? texto : texto.substring(0, fim);
        long pontoVirgula = primeira.chars().filter(c -> c == ';').count();
        long virgula = primeira.chars().filter(c -> c == ',').count();
        long tab = primeira.chars().filter(c -> c == '\t').count();
        if (tab > pontoVirgula && tab > virgula) {
            return '\t';
        }
        return pontoVirgula >= virgula && pontoVirgula > 0 ? ';' : ',';
    }

    // ------------------------------------------------------------------ comum

    private static Map<String, String> valores(List<String> cabecalho, List<String> celulas) {
        Map<String, String> mapa = new LinkedHashMap<>();
        for (int i = 0; i < cabecalho.size(); i++) {
            String chave = cabecalho.get(i);
            if (!chave.isEmpty() && !mapa.containsKey(chave)) {      // coluna repetida: vale a primeira
                mapa.put(chave, i < celulas.size() ? celulas.get(i) : "");
            }
        }
        return mapa;
    }

    private static Planilha semCabecalho(List<String> cabecalho, List<Linha> linhas) {
        if (cabecalho == null) {
            throw RegraNegocioException.of("PLANILHA_VAZIA", "A planilha está vazia");
        }
        return new Planilha(cabecalho, linhas);
    }

    private static RegraNegocioException excessoDeLinhas() {
        return RegraNegocioException.of("PLANILHA_MUITO_LONGA",
                "A planilha tem mais de " + MAX_LINHAS + " linhas. Divida o arquivo em partes menores.");
    }
}
