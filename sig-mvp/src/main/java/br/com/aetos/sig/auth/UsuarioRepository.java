package br.com.aetos.sig.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface UsuarioRepository extends JpaRepository<Usuario, UUID>, JpaSpecificationExecutor<Usuario> {

    boolean existsByEmail(String email);

    /** Um JOIN FETCH so: login nao dispara N+1 para montar os papeis do token. */
    @Query("""
            select distinct u from Usuario u
              left join fetch u.perfis vinculo
              left join fetch vinculo.perfil
             where u.email = :email
            """)
    Optional<Usuario> buscarComPerfisPorEmail(@Param("email") String email);

    @Query("""
            select distinct u from Usuario u
              left join fetch u.perfis vinculo
              left join fetch vinculo.perfil
             where u.id = :id
            """)
    Optional<Usuario> buscarComPerfisPorId(@Param("id") UUID id);
}
