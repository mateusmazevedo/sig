package br.com.aetos.sig.fiscal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReceitaFonteRepository extends JpaRepository<ReceitaFonte, UUID> {

    /** Competencia mais recente carregada para o municipio (o tenant entra sozinho). */
    Optional<ReceitaFonte> findFirstByOrderByCompetenciaDesc();

    List<ReceitaFonte> findByCompetenciaOrderByFonteAsc(LocalDate competencia);
}
