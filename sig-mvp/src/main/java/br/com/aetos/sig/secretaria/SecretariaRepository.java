package br.com.aetos.sig.secretaria;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SecretariaRepository extends JpaRepository<Secretaria, UUID> {

    Optional<Secretaria> findByCodigoIgnoreCase(String codigo);

    Optional<Secretaria> findByNomeIgnoreCase(String nome);

    boolean existsByCodigoIgnoreCase(String codigo);

    boolean existsByNomeIgnoreCase(String nome);

    List<Secretaria> findAllByOrderByNomeAsc();
}
