package br.com.aetos.sig.contrato;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Contratos de entrada e saida da API de contratos. A entidade JPA nunca sai da camada de servico. */
public final class ContratoDto {

    private ContratoDto() {}

    public record Criar(
            @NotBlank @Size(max = 30) String numero,
            @NotNull @Min(2000) @Max(2100) Integer ano,
            @Size(max = 40) String processoNumero,
            @NotNull Contrato.Modalidade modalidade,
            @NotBlank @Size(max = 4000) String objeto,
            @NotNull Contrato.TipoObjeto tipoObjeto,
            @NotNull Boolean maoDeObraDedicada,
            @NotBlank @Size(max = 20) String secretariaCodigo,
            @NotBlank @Size(max = 150) String secretariaNome,
            @NotNull @Pattern(regexp = "\\d{14}", message = "CNPJ deve ter 14 digitos, sem pontuacao") String fornecedorCnpj,
            @NotBlank @Size(max = 200) String fornecedorRazaoSocial,
            @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal valorInicial,
            @NotNull LocalDate dataAssinatura,
            @NotNull LocalDate vigenciaInicio,
            @NotNull LocalDate vigenciaFimOriginal,
            @Size(max = 100) String gestorUsuario,
            @Size(max = 100) String fiscalUsuario,
            @Size(max = 60) String pncpId) {}

    public record Resposta(
            UUID id, String numero, int ano, String objeto,
            Contrato.Modalidade modalidade, Contrato.TipoObjeto tipoObjeto, boolean maoDeObraDedicada,
            String secretariaCodigo, String secretariaNome, String fornecedorCnpj, String fornecedorRazaoSocial,
            BigDecimal valorInicial, BigDecimal valorAtual, BigDecimal acrescimoAcumulado,
            BigDecimal limiteAcrescimoPct, BigDecimal limiteAcrescimoValor, BigDecimal saldoAcrescimo,
            Contrato.NivelAlertaAditivo nivelAlertaAditivo,
            LocalDate vigenciaInicio, LocalDate vigenciaFimAtual, LocalDate vigenciaMaximaLegal, long diasParaVencimento,
            Contrato.Status status, String gestorUsuario, String fiscalUsuario, long version) {

        public static Resposta de(Contrato c, LocalDate hoje) {
            return new Resposta(
                    c.getId(), c.getNumero(), c.getAno(), c.getObjeto(),
                    c.getModalidade(), c.getTipoObjeto(), c.isMaoDeObraDedicada(),
                    c.getSecretariaCodigo(), c.getSecretariaNome(), c.getFornecedorCnpj(), c.getFornecedorRazaoSocial(),
                    c.getValorInicial(), c.getValorAtual(), c.getAcrescimoAcumulado(),
                    c.getLimiteAcrescimoPct(), c.limiteAcrescimoValor(), c.saldoAcrescimo(),
                    c.nivelAlertaAditivo(),
                    c.getVigenciaInicio(), c.getVigenciaFimAtual(), c.getVigenciaMaximaLegal(),
                    c.diasParaVencimento(hoje),
                    c.getStatus(), c.getGestorUsuario(), c.getFiscalUsuario(), c.getVersion());
        }
    }

    /**
     * Regras que dependem do tipo (valor obrigatorio, nova vigencia) ficam no service, que conhece
     * o contrato. Aqui so o que e verdade independentemente do contrato.
     */
    public record AditivoCriar(
            @NotNull AditivoContrato.Tipo tipo,
            @PositiveOrZero @Digits(integer = 13, fraction = 2) BigDecimal valorVariacao,
            LocalDate novaVigenciaFim,
            LocalDate dataAssinatura,
            @NotBlank @Size(max = 4000) String justificativa,
            @Size(max = 120) String baseLegal,
            /** true (padrao): entra em vigor e consome o limite; false: salva como rascunho. */
            Boolean efetivar) {}

    public record AditivoResposta(
            UUID id, UUID contratoId, int numeroAditivo, AditivoContrato.Tipo tipo, AditivoContrato.Status status,
            BigDecimal valorVariacao, LocalDate novaVigenciaFim, LocalDate vigenciaFimAnterior,
            LocalDate dataAssinatura, String justificativa, String baseLegal,
            /** Situacao do contrato logo apos o aditivo (saldo de acrescimo, nova vigencia). */
            Resposta contrato) {

        public static AditivoResposta de(AditivoContrato a, Contrato c, LocalDate hoje) {
            return new AditivoResposta(
                    a.getId(), c.getId(), a.getNumeroAditivo(), a.getTipo(), a.getStatus(),
                    a.getValorVariacao(), a.getNovaVigenciaFim(), a.getVigenciaFimAnterior(),
                    a.getDataAssinatura(), a.getJustificativa(), a.getBaseLegal(),
                    Resposta.de(c, hoje));
        }
    }

    /**
     * Contagem CUMULATIVA de contratos vigentes: ate30Dias esta contido em ate60Dias, que esta
     * contido em ate90Dias. "vencidosSemEncerramento" sao vigentes com a data final ja passada.
     */
    public record Alertas(LocalDate referencia, long ate30Dias, long ate60Dias, long ate90Dias,
                          long vencidosSemEncerramento) {}

    /** Faixa de vencimento do radar. */
    public enum FaixaVencimento { VENCIDO, ATE_30, ATE_60, ATE_90 }

    public enum PrioridadeRadar { CRITICA, ALTA, MEDIA }

    /**
     * Um contrato vigente que pede atencao. {@code usoLimiteAditivoPct}: acrescimos acumulados sobre o limite legal
     * (Lei 14.133, art. 125: 25%, ou 50% em reforma). {@code processoId}: processo mais recente ligado ao contrato
     * (para abrir no Modo Despacho); nulo se ainda nao ha processo.
     */
    public record RadarItem(UUID id, String numero, short ano, String objeto, String secretariaNome, String fornecedor,
                            BigDecimal valorAtual, LocalDate vigenciaFim, long diasParaVencer, FaixaVencimento faixa,
                            Contrato.NivelAlertaAditivo nivelAditivo, BigDecimal usoLimiteAditivoPct,
                            BigDecimal limiteAcrescimoPct, boolean semFiscal, PrioridadeRadar prioridade,
                            List<String> motivos, UUID processoId) {
        public RadarItem comProcesso(UUID processo) {
            return new RadarItem(id, numero, ano, objeto, secretariaNome, fornecedor, valorAtual, vigenciaFim, diasParaVencer,
                    faixa, nivelAditivo, usoLimiteAditivoPct, limiteAcrescimoPct, semFiscal, prioridade, motivos, processo);
        }
    }

    public record RadarResumo(long vencidos, long ate30Dias, long ate60Dias, long ate90Dias, long aditivosNoLimite,
                              long semFiscal, long total) {}

    /** {@code truncado}: ha mais itens do que os devolvidos (o resumo sempre conta todos). */
    public record Radar(LocalDate referencia, RadarResumo resumo, List<RadarItem> itens, boolean truncado) {}
}
