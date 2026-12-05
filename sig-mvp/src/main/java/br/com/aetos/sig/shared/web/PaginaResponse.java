package br.com.aetos.sig.shared.web;

import org.springframework.data.domain.Page;

import java.util.List;
import java.util.function.Function;

/** Envelope estavel de paginacao (serializar Page direto expoe detalhes internos e muda entre versoes). */
public record PaginaResponse<T>(List<T> conteudo, int pagina, int tamanho, long total, int totalPaginas) {

    public static <E, T> PaginaResponse<T> de(Page<E> page, Function<E, T> conversor) {
        return new PaginaResponse<>(
                page.getContent().stream().map(conversor).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }
}
