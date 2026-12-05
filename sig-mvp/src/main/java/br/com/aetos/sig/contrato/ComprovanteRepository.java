package br.com.aetos.sig.contrato;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ComprovanteRepository extends JpaRepository<ComprovanteTerceirizada, UUID> {

    Optional<ComprovanteTerceirizada> findByContratoIdAndCompetenciaAndTipoComprovante(
            UUID contratoId, LocalDate competencia, ComprovanteTerceirizada.TipoComprovante tipo);

    List<ComprovanteTerceirizada> findByContratoIdAndCompetenciaOrderByTipoComprovante(
            UUID contratoId, LocalDate competencia);
}
