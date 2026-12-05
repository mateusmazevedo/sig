package br.com.aetos.sig.auth;

import br.com.aetos.sig.shared.persistence.BaseEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Vinculo usuario x perfil. O tenant_id e preenchido pelo Hibernate (@TenantId) como em toda entidade. */
@Entity
@Table(name = "usuario_perfil")
@Getter
@Setter
@NoArgsConstructor
public class UsuarioPerfil extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "usuario_id", nullable = false, updatable = false)
    private Usuario usuario;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "perfil_id", nullable = false, updatable = false)
    private Perfil perfil;
}
