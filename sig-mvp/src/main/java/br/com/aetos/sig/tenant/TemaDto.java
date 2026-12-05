package br.com.aetos.sig.tenant;

/** Tema visual do municipio. Forma identica ao TemaTenant do front. */
public final class TemaDto {

    private TemaDto() {}

    public record Cores(String primaria, String secundaria) {}

    public record Resposta(String nome, String brasaoUrl, Cores cores) {}
}
