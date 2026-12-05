package br.com.aetos.sig.risco;

/** Semaforo do Escudo de Risco. A ordem importa: o nivel de um processo e o MAIOR entre os seus achados. */
public enum NivelRisco {
    VERDE, AMARELO, VERMELHO;

    public NivelRisco ou(NivelRisco outro) {
        return outro.ordinal() > ordinal() ? outro : this;
    }
}
