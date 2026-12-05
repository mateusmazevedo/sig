package br.com.aetos.sig.auditoria;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface AuditoriaLogRepository extends JpaRepository<AuditoriaLog, UUID> {

    /** Eventos de uma entidade, do mais antigo ao mais recente (o municipio entra sozinho pelo @TenantId). */
    List<AuditoriaLog> findByEntidadeAndEntidadeIdOrderByDataHoraAscIdAsc(String entidade, UUID entidadeId);

    List<AuditoriaLog> findByEntidadeAndEntidadeIdInOrderByDataHoraAscIdAsc(String entidade, Collection<UUID> entidadeIds);
}
