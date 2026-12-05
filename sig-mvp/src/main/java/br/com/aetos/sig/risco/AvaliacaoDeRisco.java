package br.com.aetos.sig.risco;

import java.util.Comparator;
import java.util.List;

/** Resultado do Escudo para um processo: o semaforo e os achados que o justificam (mais graves primeiro). */
public record AvaliacaoDeRisco(NivelRisco nivel, List<Achado> achados) {

    public static AvaliacaoDeRisco de(List<Achado> achados) {
        List<Achado> ordenados = achados.stream()
                .sorted(Comparator.comparing(Achado::nivel).reversed()).toList();
        NivelRisco nivel = NivelRisco.VERDE;
        for (Achado a : ordenados) nivel = nivel.ou(a.nivel());
        return new AvaliacaoDeRisco(nivel, ordenados);
    }
}
