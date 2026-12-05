package br.com.aetos.sig.fiscal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CaixaObrigacaoRepository extends JpaRepository<CaixaObrigacao, UUID> {

    /** Competencia mais recente carregada para o municipio (o tenant entra sozinho). */
    Optional<CaixaObrigacao> findFirstByOrderByCompetenciaDesc();

    Optional<CaixaObrigacao> findByCompetencia(LocalDate competencia);
}
