package br.com.aetos.sig.fiscal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExecucaoSecretariaRepository extends JpaRepository<ExecucaoSecretaria, UUID> {

    /** Competencia mais recente da secretaria (usuario de secretaria so enxerga a propria). */
    Optional<ExecucaoSecretaria> findFirstBySecretariaIdOrderByCompetenciaDesc(UUID secretariaId);

    /** Competencia mais recente carregada para o municipio (o tenant entra sozinho). */
    Optional<ExecucaoSecretaria> findFirstByOrderByCompetenciaDesc();

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "secretaria")
    List<ExecucaoSecretaria> findByCompetencia(LocalDate competencia);
}
