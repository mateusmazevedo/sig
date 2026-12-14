package br.com.aetos.sig.folha;

import br.com.aetos.sig.shared.error.RegraNegocioException;

/**
 * CPF mascarado no formato ***.456.789-** (so os digitos do meio). O CPF completo e validado em tamanho e NUNCA
 * sai desta classe: o que se grava e o que se devolve e a forma mascarada.
 */
final class CpfMascara {

    private CpfMascara() {}

    static String mascarar(String cpf) {
        String digitos = cpf == null ? "" : cpf.replaceAll("\\D", "");
        if (digitos.length() != 11 || digitos.chars().allMatch(c -> c == digitos.charAt(0))) {
            throw RegraNegocioException.of("CPF_INVALIDO", "CPF com 11 dígitos é obrigatório na planilha");
        }
        return "***." + digitos.substring(3, 6) + "." + digitos.substring(6, 9) + "-**";
    }
}
