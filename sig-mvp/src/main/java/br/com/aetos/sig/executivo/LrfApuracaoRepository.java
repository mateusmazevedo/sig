package br.com.aetos.sig.executivo;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface LrfApuracaoRepository extends JpaRepository<LrfApuracaoMensal, UUID> {

    Optional<LrfApuracaoMensal> findFirstByOrderByCompetenciaDesc();

    /** Ultimas 12 apuracoes (base da tendencia do Termometro fiscal), da mais recente para a mais antiga. */
    java.util.List<LrfApuracaoMensal> findTop12ByOrderByCompetenciaDesc();
}
