package br.com.aetos.sig.secretaria;

import br.com.aetos.sig.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Secretaria do municipio. Usuarios de secretaria e os registros fiscais e de contrato se vinculam a ela. */
@Entity
@Table(name = "secretaria")
@Getter
@Setter
@NoArgsConstructor
public class Secretaria extends BaseEntity {

    @Column(nullable = false, updatable = false, length = 20)
    private String codigo;

    @Column(nullable = false, length = 150)
    private String nome;

    @Column(nullable = false)
    private boolean ativo = true;
}
