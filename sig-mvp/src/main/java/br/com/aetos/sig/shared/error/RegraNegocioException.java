package br.com.aetos.sig.shared.error;

import lombok.Getter;

import java.util.Map;

/** 422: o pedido e bem formado, mas viola uma regra de negocio (Lei 14.133/21, LRF, politica do tenant). */
@Getter
public class RegraNegocioException extends RuntimeException {

    private final String codigo;
    private final Map<String, Object> detalhes;

    public RegraNegocioException(String codigo, String mensagem, Map<String, Object> detalhes) {
        super(mensagem);
        this.codigo = codigo;
        this.detalhes = detalhes;
    }

    public static RegraNegocioException of(String codigo, String mensagem) {
        return new RegraNegocioException(codigo, mensagem, Map.of());
    }
}
