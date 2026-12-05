package br.com.aetos.sig.auth;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/** Regras da senha escolhida pelo proprio usuario. */
public final class PoliticaSenha {

    public static final int MINIMO = 8;
    public static final int MAXIMO_BYTES = 72; // o BCrypt ignora o que passa disso

    private PoliticaSenha() {}

    /** @return o motivo da recusa, ou vazio se a senha atende. */
    public static Optional<String> violacao(String senha, String email) {
        if (senha == null || senha.length() < MINIMO) {
            return Optional.of("A senha deve ter pelo menos " + MINIMO + " caracteres");
        }
        if (senha.getBytes(StandardCharsets.UTF_8).length > MAXIMO_BYTES) {
            return Optional.of("A senha é longa demais (máximo de " + MAXIMO_BYTES + " bytes)");
        }
        if (senha.chars().noneMatch(Character::isLetter) || senha.chars().noneMatch(Character::isDigit)) {
            return Optional.of("A senha deve combinar letras e números");
        }
        if (email != null && senha.equalsIgnoreCase(email)) {
            return Optional.of("A senha não pode ser igual ao e-mail");
        }
        return Optional.empty();
    }
}
