package br.com.aetos.sig.fiscal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FolhaVinculoRepository extends JpaRepository<FolhaVinculo, UUID> {

    /** Competencia mais recente carregada para o municipio (o tenant entra sozinho). */
    Optional<FolhaVinculo> findFirstByOrderByCompetenciaDesc();

    List<FolhaVinculo> findByCompetenciaOrderByVinculoAsc(LocalDate competencia);
}
