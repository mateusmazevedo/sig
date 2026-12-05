package br.com.aetos.sig.fiscal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DividaAtivaRepository extends JpaRepository<DividaAtiva, UUID> {

    Optional<DividaAtiva> findFirstByOrderByCompetenciaDesc();

    List<DividaAtiva> findByCompetencia(LocalDate competencia);
}
