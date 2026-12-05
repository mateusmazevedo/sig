package br.com.aetos.sig.auth;

/** Papeis do SIG. O nome e o que vai na claim "roles" do JWT e nos @PreAuthorize (hasRole). */
public enum Papel {
    PREFEITO,
    SECRETARIO,
    GESTOR_CONTRATO,
    FISCAL,
    CONTROLE_INTERNO,
    FINANCEIRO,
    TERCEIRIZADA,
    /** Administra os usuarios do PROPRIO municipio. */
    ADMIN_LOCAL,
    /** Equipe da plataforma: administra usuarios do proprio municipio (o raiz) e e o unico que concede MASTER. */
    MASTER
}
