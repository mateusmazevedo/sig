package br.com.aetos.sig.contrato;

import br.com.aetos.sig.contrato.ComprovanteTerceirizada.TipoComprovante;
import br.com.aetos.sig.shared.tenant.TenantParametros.ModoBloqueio;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

public final class ComprovanteDto {

    private ComprovanteDto() {}

    public record GerarPendencias(@NotNull UUID contratoId, @NotNull YearMonth competencia) {}

    /**
     * O arquivo ja foi enviado ao armazenamento de objetos (URL pre-assinada); a API recebe so a
     * referencia e o hash SHA-256, que prova que o arquivo validado e o enviado.
     */
    public record Enviar(
            @Size(max = 60) String numeroDocumento,
            @PositiveOrZero @Digits(integer = 13, fraction = 2) BigDecimal valorRecolhido,
            @PositiveOrZero @Max(100_000) Integer qtdColaboradores,
            @NotBlank @Size(max = 2048) String arquivoUri,
            @NotBlank @Size(max = 255) String arquivoNome,
            @NotNull @Pattern(regexp = "^[0-9a-fA-F]{64}$", message = "deve ser um SHA-256 em hexadecimal (64 caracteres)")
            String arquivoHashSha256) {}

    public record Rejeitar(@NotBlank @Size(max = 2000) String motivo) {}

    public record Resposta(
            UUID id, UUID contratoId, YearMonth competencia, TipoComprovante tipo,
            ComprovanteTerceirizada.Status status, String numeroDocumento, BigDecimal valorRecolhido,
            Integer qtdColaboradores, String arquivoNome, String arquivoHashSha256,
            Instant enviadoEm, String enviadoPor, Instant validadoEm, String validadoPor, String motivoRejeicao) {

        public static Resposta de(ComprovanteTerceirizada k) {
            return new Resposta(
                    k.getId(), k.getContrato().getId(), YearMonth.from(k.getCompetencia()), k.getTipoComprovante(),
                    k.getStatus(), k.getNumeroDocumento(), k.getValorRecolhido(),
                    k.getQtdColaboradores(), k.getArquivoNome(), k.getArquivoHashSha256(),
                    k.getEnviadoEm(), k.getEnviadoPor(), k.getValidadoEm(), k.getValidadoPor(), k.getMotivoRejeicao());
        }
    }

    /** Comprovante com a identificacao do contrato, para o relatorio em PDF. */
    public record Detalhe(Resposta comprovante, String contratoNumero, int contratoAno, String contratoObjeto,
                          String fornecedorRazaoSocial, String fornecedorCnpj) {}

    /**
     * Resposta ao financeiro: a nota fiscal da competencia pode seguir para liquidacao?
     * Em modo ALERTA o pagamento segue, mas "pendentes" avisa o que falta; em BLOQUEIO so segue com os 3 validados.
     */
    public record Liberacao(UUID contratoId, YearMonth competencia, boolean pagamentoLiberado,
                            ModoBloqueio modo, List<TipoComprovante> pendentes, String motivo) {}
}
