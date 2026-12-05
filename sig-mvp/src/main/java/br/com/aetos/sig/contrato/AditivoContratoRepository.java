package br.com.aetos.sig.contrato;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface AditivoContratoRepository extends JpaRepository<AditivoContrato, UUID> {

    List<AditivoContrato> findByContratoIdOrderByNumeroAditivo(UUID contratoId);

    /** null quando o contrato ainda nao tem aditivos. */
    @Query("select max(a.numeroAditivo) from AditivoContrato a where a.contrato.id = :contratoId")
    Short maiorNumero(@Param("contratoId") UUID contratoId);
}
