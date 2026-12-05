package br.com.aetos.sig.executivo;

import br.com.aetos.sig.executivo.ProjecaoFiscalDto.Minimo;
import br.com.aetos.sig.executivo.ProjecaoFiscalDto.Risco;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Contrato do simulador de cenarios orcamentarios. Tudo o que sai daqui e SIMULADO: nada disto vai para o banco real. */
public final class SimuladorDto {

    private SimuladorDto() {}

    /**
     * As premissas testadas. Campo omitido = sem mudanca (0). {@code mesesDeEfeito}: quantos meses dos 12 da janela da
     * LRF o reajuste e as contratacoes pesam (12 = ano cheio; reajuste a partir de julho = 6). {@code horizonteMeses}:
     * quantos meses o caixa projetado olha a frente.
     */
    public record Premissas(
            @DecimalMin("-30.0") @DecimalMax("100.0") BigDecimal reajusteSalarialPct,
            @Min(0) @Max(100000) Integer novosServidores,
            @DecimalMin("0.00") @DecimalMax("1000000.00") BigDecimal salarioMedioNovos,
            @DecimalMin("0.0") @DecimalMax("90.0") BigDecimal quedaArrecadacaoPct,
            @Min(1) @Max(12) Integer mesesDeEfeito,
            @Min(1) @Max(24) Integer horizonteMeses) {

        public Premissas {
            reajusteSalarialPct = reajusteSalarialPct == null ? BigDecimal.ZERO : reajusteSalarialPct;
            novosServidores = novosServidores == null ? 0 : novosServidores;
            salarioMedioNovos = salarioMedioNovos == null ? BigDecimal.ZERO : salarioMedioNovos;
            quedaArrecadacaoPct = quedaArrecadacaoPct == null ? BigDecimal.ZERO : quedaArrecadacaoPct;
            mesesDeEfeito = mesesDeEfeito == null ? 12 : mesesDeEfeito;
            horizonteMeses = horizonteMeses == null ? 12 : horizonteMeses;
        }

        public static Premissas nenhuma() {
            return new Premissas(null, null, null, null, null, null);
        }
    }

    public record Salvar(@NotBlank @Size(max = 120) String nome, @NotNull @Valid Premissas premissas) {}

    /** Despesa com pessoal sobre a RCL: antes e depois, com os limites e o quanto cabe de reajuste. */
    public record Pessoal(
            BigDecimal percentualBase, NivelLrf nivelBase, BigDecimal percentualCenario, NivelLrf nivelCenario,
            BigDecimal variacaoPp, BigDecimal limitePct, BigDecimal alertaPct, BigDecimal prudencialPct,
            BigDecimal despesaBase, BigDecimal despesaCenario, BigDecimal rclBase, BigDecimal rclCenario,
            BigDecimal impactoReajuste, BigDecimal custoNovosServidores,
            BigDecimal folgaBase, BigDecimal folgaCenario,
            BigDecimal reajusteMaximoPrudencialPct, BigDecimal reajusteMaximoLegalPct,
            Risco risco, String mensagem) {}

    /** {@code depois} usa a mesma estrutura do termometro; {@code aplicadoAntesPct} e o que a carga trouxe. */
    public record MinimoSimulado(String area, BigDecimal aplicadoAntesPct, BigDecimal aplicadoDepoisPct, Minimo depois, boolean piorou) {}

    public record PontoCaixa(int mes, BigDecimal base, BigDecimal cenario) {}

    public record Caixa(BigDecimal disponibilidadeAtual, BigDecimal perdaReceitaMensal, BigDecimal custoAdicionalMensal,
                        BigDecimal impactoMensal, List<PontoCaixa> serie, Integer mesDeRuptura, Risco risco, String mensagem) {}

    /** {@code simulado} e sempre true: marca que nenhum dado real foi alterado. */
    public record Resultado(boolean simulado, Instant geradoEm, Premissas premissas, LocalDate competenciaLrf,
                            Pessoal pessoal, List<MinimoSimulado> minimos, boolean baseDosMinimosEstimada, Caixa caixa,
                            Risco veredito, List<String> alertas, List<String> pressupostos) {}

    public record CenarioSalvo(UUID id, String nome, Instant criadoEm, String criadoPor, Premissas premissas, JsonNode resumo) {}
}
