package br.com.aetos.sig.processo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ProcessoDto {

    private ProcessoDto() {}

    /** Corpo de POST /processos/{id}/tramitar. A acao e um codigo do fluxo (ENVIAR, EMITIR_PARECER...). */
    public record Encaminhar(
            @NotBlank @Size(max = 60) String mesaDestino,
            @Min(1) @Max(365) Integer prazoDias,
            @NotBlank @Size(min = 5, max = 500) String motivo) {}

    public record Tramitar(
            @NotBlank @Size(max = 40) @Pattern(regexp = "^[A-Z][A-Z0-9_]*$", message = "acao deve ser um codigo em MAIUSCULAS") String acao,
            @Size(max = 500) String motivo) {}

    public record Resumo(UUID id, String numero, String tipo, String assunto, String prioridade,
                         String statusAtual, String mesaAtual, Instant entrouNaMesaEm, Instant prazoFinal) {
        static Resumo de(Processo p) {
            return new Resumo(p.getId(), p.getNumero(), p.getTipo(), p.getAssunto(), p.getPrioridade().name(),
                    p.getStatusAtual(), p.getMesaAtual(), p.getEntrouNaMesaEm(), p.getPrazoFinal());
        }
    }

    /**
     * Uma etapa CONCLUIDA: a mesa que o processo deixou. Quem despachou, a acao e quanto tempo ficou ali.
     * O tempo vai em segundos (o front formata "2 dias e 4 horas").
     */
    public record Etapa(UUID id, String status, String mesa, String acao, UUID atorId, String atorNome,
                        String proximoStatus, String proximaMesa, long tempoNaMesaSegundos, Instant despachadoEm,
                        String motivo) {}

    /** Onde o processo esta AGORA (a etapa pendente). */
    public record EtapaAtual(String status, String mesa, Instant desde, long tempoDecorridoSegundos,
                             Instant prazoFinal, boolean atrasado) {}

    /** Ordem cronologica (a mais antiga primeiro); a etapa atual vem a parte, no fim da linha. */
    public record LinhaDoTempo(Resumo processo, List<Etapa> etapas, EtapaAtual atual) {}

    /** Um evento da trilha de auditoria do processo (somente leitura; vem da auditoria_log imutavel). */
    public record EventoAuditoria(UUID id, String acao, String categoria, String descricao, String usuarioEmail,
                                  String detalhe, Instant dataHora) {}
}
