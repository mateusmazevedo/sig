package br.com.aetos.sig.auth;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Senha provisoria: 14 caracteres de SecureRandom, sem os de leitura ambigua (0/O, 1/l/I), sempre com
 * maiuscula, minuscula e digito (passa na PoliticaSenha). Mostrada UMA vez a quem administra e valida so ate a troca.
 */
public final class GeradorSenha {

    private static final String MAIUSCULAS = "ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final String MINUSCULAS = "abcdefghijkmnpqrstuvwxyz";
    private static final String DIGITOS = "23456789";
    private static final String TODOS = MAIUSCULAS + MINUSCULAS + DIGITOS;
    private static final int TAMANHO = 14;
    private static final SecureRandom ALEATORIO = new SecureRandom();

    private GeradorSenha() {}

    public static String gerar() {
        return gerar(ALEATORIO);
    }

    static String gerar(Random random) {
        List<Character> chars = new ArrayList<>(TAMANHO);
        chars.add(sortear(MAIUSCULAS, random));
        chars.add(sortear(MINUSCULAS, random));
        chars.add(sortear(DIGITOS, random));
        while (chars.size() < TAMANHO) chars.add(sortear(TODOS, random));
        Collections.shuffle(chars, random);
        StringBuilder senha = new StringBuilder(TAMANHO);
        chars.forEach(senha::append);
        return senha.toString();
    }

    private static char sortear(String alfabeto, Random random) {
        return alfabeto.charAt(random.nextInt(alfabeto.length()));
    }
}
