package br.com.aetos.sig.auth;

import br.com.aetos.sig.shared.persistence.BaseEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Usuario de um municipio. A senha so existe como hash BCrypt. Depois de MAX_FALHAS senhas
 * erradas seguidas a conta fica bloqueada por BLOQUEIO, o que barra adivinhacao de senha.
 */
@Entity
@Table(name = "usuario")
@Getter
@Setter
@NoArgsConstructor
public class Usuario extends BaseEntity {

    public static final int MAX_FALHAS = 5;
    public static final Duration BLOQUEIO = Duration.ofMinutes(15);

    @Column(nullable = false, length = 254)
    private String email;

    @Column(nullable = false, length = 150)
    private String nome;

    @Column(name = "senha_hash", nullable = false, length = 100)
    private String senhaHash;

    @Column(nullable = false)
    private boolean ativo = true;

    /** Preenchido so para usuarios de empresa terceirizada (limita o acesso ao proprio contrato). */
    @Column(name = "fornecedor_cnpj", length = 14)
    private String fornecedorCnpj;

    /** Secretaria do usuario (nulo = sem secretaria). Define o escopo de SECRETARIO e GESTOR_CONTRATO. */
    @Column(name = "secretaria_id")
    private java.util.UUID secretariaId;

    /**
     * Celular para o gatilho de WhatsApp do Anti-Gaveta: so digitos, DDD + numero (10 ou 11). Opcional.
     * O codigo do pais (55) e acrescentado pelo relay no envio, nao fica gravado.
     */
    @Column(name = "telefone_whatsapp", length = 11)
    private String telefoneWhatsapp;

    @Column(name = "tentativas_falhas", nullable = false)
    private short tentativasFalhas;

    @Column(name = "bloqueado_ate")
    private Instant bloqueadoAte;

    @Column(name = "ultimo_login_em")
    private Instant ultimoLoginEm;

    /** Senha provisoria (bootstrap ou redefinicao por um administrador): precisa ser trocada pelo dono. */
    @Column(name = "deve_trocar_senha", nullable = false)
    private boolean deveTrocarSenha;

    @OneToMany(mappedBy = "usuario", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<UsuarioPerfil> perfis = new LinkedHashSet<>();

    /** E-mail e sempre guardado em minusculas (a constraint do banco exige). */
    public void setEmail(String email) {
        this.email = email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    public boolean bloqueadoEm(Instant agora) {
        return bloqueadoAte != null && bloqueadoAte.isAfter(agora);
    }

    public void registrarFalha(Instant agora) {
        tentativasFalhas++;
        if (tentativasFalhas >= MAX_FALHAS) {
            bloqueadoAte = agora.plus(BLOQUEIO);
            tentativasFalhas = 0;
        }
    }

    public void registrarSucesso(Instant agora) {
        tentativasFalhas = 0;
        bloqueadoAte = null;
        ultimoLoginEm = agora;
    }

    /** Libera a conta: zera as falhas e o bloqueio temporario. */
    public void desbloquear() {
        tentativasFalhas = 0;
        bloqueadoAte = null;
    }

    /** @param provisoria true quando quem define a senha NAO e o dono (obriga a troca no proximo acesso) */
    public void definirSenha(String novoHash, boolean provisoria) {
        this.senhaHash = novoHash;
        this.deveTrocarSenha = provisoria;
        desbloquear();
    }

    public boolean possuiPapel(Papel papel) {
        return perfis.stream().anyMatch(vinculo -> vinculo.getPerfil().getCodigo() == papel);
    }

    public void atribuir(Perfil perfil) {
        UsuarioPerfil vinculo = new UsuarioPerfil();
        vinculo.setUsuario(this);
        vinculo.setPerfil(perfil);
        perfis.add(vinculo);
    }

    public List<Papel> papeis() {
        return perfis.stream().map(vinculo -> vinculo.getPerfil().getCodigo()).sorted().toList();
    }

    /** Copia defensiva para quem so precisa dos papeis. */
    public List<Papel> papeisCopia() {
        return new ArrayList<>(papeis());
    }
}
