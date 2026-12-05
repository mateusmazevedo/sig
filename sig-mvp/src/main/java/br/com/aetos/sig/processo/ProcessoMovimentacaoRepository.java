package br.com.aetos.sig.processo;

import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.UUID;

/** Somente leitura: o historico so e escrito pela trigger do banco. */
public interface ProcessoMovimentacaoRepository extends Repository<ProcessoMovimentacao, UUID> {

    List<ProcessoMovimentacao> findByProcessoIdOrderByCriadoEmAscIdAsc(UUID processoId);
}
