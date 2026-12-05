package br.com.aetos.sig.risco;

import br.com.aetos.sig.contrato.Contrato;
import br.com.aetos.sig.contrato.ContratoRepository;
import br.com.aetos.sig.processo.Processo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Escudo de Risco: varre o processo com todas as regras antes de ele chegar a mesa de quem decide.
 * Somente leitura. O nivel do processo e o do pior achado; sem achados, VERDE.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EscudoDeRiscoService {

    private final List<RegraDeRisco> regras;
    private final ContratoRepository contratos;

    public AvaliacaoDeRisco avaliar(Processo processo) {
        Contrato contrato = processo.getContratoId() == null ? null
                : contratos.findById(processo.getContratoId()).orElse(null);
        return avaliar(processo, contrato);
    }

    /** Varios processos de uma vez: os contratos vem numa consulta so (a fila nao faz uma busca por card). */
    public Map<UUID, AvaliacaoDeRisco> avaliar(List<Processo> processos) {
        var ids = processos.stream().map(Processo::getContratoId).filter(Objects::nonNull).distinct().toList();
        Map<UUID, Contrato> porId = new HashMap<>();
        if (!ids.isEmpty()) contratos.findAllById(ids).forEach(c -> porId.put(c.getId(), c));

        Map<UUID, AvaliacaoDeRisco> resultado = new HashMap<>();
        for (Processo p : processos) {
            resultado.put(p.getId(), avaliar(p, p.getContratoId() == null ? null : porId.get(p.getContratoId())));
        }
        return resultado;
    }

    /** Avalia com o contrato ja em maos (quem ja o carregou nao paga uma segunda consulta). */
    public AvaliacaoDeRisco avaliar(Processo processo, Contrato contrato) {
        var ctx = new ContextoDeRisco(processo, contrato);
        return AvaliacaoDeRisco.de(regras.stream().flatMap(r -> r.avaliar(ctx).stream()).toList());
    }
}
