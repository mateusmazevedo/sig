package br.com.aetos.sig.processo;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** So o que o service precisa: sem delete (processo nunca e apagado; o banco tambem recusa). */
public interface ProcessoRepository extends Repository<Processo, UUID> {

    Processo save(Processo processo);

    Processo saveAndFlush(Processo processo);

    Optional<Processo> findById(UUID id);

    /** SELECT ... FOR UPDATE: duas tramitacoes do mesmo processo nao se atropelam. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Processo p where p.id = :id")
    Optional<Processo> findByIdParaAtualizar(@Param("id") UUID id);

    /** A fila de despacho de um tipo: mais urgente primeiro (prazo mais proximo; sem prazo, por ultimo). */
    List<Processo> findByTipoAndStatusAtualInOrderByPrazoFinalAscEntrouNaMesaEmAsc(
            String tipo, Collection<String> status, Pageable pageable);

    long countByTipoAndStatusAtualIn(String tipo, Collection<String> status);

    /**
     * Listagem do painel de processos. Filtro vazio ("") nao restringe: o parametro vai sempre preenchido,
     * porque um null nao tem tipo para o PostgreSQL em "x is null". O RLS isola o municipio.
     */
    @Query("select p from Processo p where (:tipo = '' or p.tipo = :tipo) and (:status = '' or p.statusAtual = :status)")
    Page<Processo> listar(@Param("tipo") String tipo, @Param("status") String status, Pageable pageable);

    boolean existsByNumero(String numero);

    /** Processo mais recente ligado ao contrato (alimenta o botao do Radar de Contratos). */
    Optional<Processo> findFirstByContratoIdOrderByCreatedAtDesc(UUID contratoId);

    /** Todos os processos do contrato, do mais antigo ao mais novo (Dossie TCE). */
    List<Processo> findByContratoIdOrderByCreatedAtAsc(UUID contratoId);
}
