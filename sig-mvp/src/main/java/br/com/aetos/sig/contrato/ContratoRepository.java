package br.com.aetos.sig.contrato;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface ContratoRepository extends JpaRepository<Contrato, UUID>, JpaSpecificationExecutor<Contrato> {

    /** Numero + ano sao unicos por tenant, nao globalmente. */
    Optional<Contrato> findByNumeroAndAno(String numero, short ano);

    boolean existsByNumeroAndAno(String numero, short ano);

    /** SELECT ... FOR UPDATE: serializa aditivos do mesmo contrato (numeracao e soma do limite). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Contrato c where c.id = :id")
    Optional<Contrato> findByIdParaAtualizar(@Param("id") UUID id);

    /** Atendido pelo indice parcial ix_contrato_vencimento. */
    long countByStatusAndVigenciaFimAtualBetween(Contrato.Status status, LocalDate de, LocalDate ate);

    long countByStatusAndVigenciaFimAtualBefore(Contrato.Status status, LocalDate data);

    @Modifying
    @Query("update Contrato c set c.objeto = :objeto where c.id = :id")
    int atualizarObjeto(@Param("id") UUID id, @Param("objeto") String objeto);
}
