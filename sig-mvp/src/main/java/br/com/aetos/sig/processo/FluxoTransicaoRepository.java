package br.com.aetos.sig.processo;

import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.UUID;

/** Somente leitura. O RLS entrega o padrao (tenant NULL) e as arestas do municipio logado. */
public interface FluxoTransicaoRepository extends Repository<FluxoTransicao, UUID> {

    List<FluxoTransicao> findByTipoAndStatusAtualAndAcao(String tipo, String statusAtual, String acao);

    List<FluxoTransicao> findByTipoAndStatusAtual(String tipo, String statusAtual);

    /** Todas as arestas visiveis (padrao + proprias): a tabela e pequena e o RLS ja filtra. */
    List<FluxoTransicao> findAll();

    List<FluxoTransicao> findByTipo(String tipo);

    boolean existsByTenantIdAndTipo(UUID tenantId, String tipo);
}
