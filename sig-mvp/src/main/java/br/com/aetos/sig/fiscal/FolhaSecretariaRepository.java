package br.com.aetos.sig.fiscal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FolhaSecretariaRepository extends JpaRepository<FolhaSecretaria, UUID> {

    /** Competencia mais recente da secretaria (usuario de secretaria so enxerga a propria). */
    Optional<FolhaSecretaria> findFirstBySecretariaIdOrderByCompetenciaDesc(UUID secretariaId);

    /** Competencia mais recente carregada para o municipio (o tenant entra sozinho). */
    Optional<FolhaSecretaria> findFirstByOrderByCompetenciaDesc();

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "secretaria")
    List<FolhaSecretaria> findByCompetencia(LocalDate competencia);
}
