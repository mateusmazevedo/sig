package br.com.aetos.sig.processo;

import br.com.aetos.sig.processo.CondicaoDeFluxo.Resultado;
import br.com.aetos.sig.risco.AvaliacaoDeRisco;
import br.com.aetos.sig.risco.NivelRisco;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CondicaoDeFluxoTest {

    private static Processo comValor(String v) {
        Processo p = new Processo();
        p.setValorEnvolvido(v == null ? null : new BigDecimal(v));
        return p;
    }

    private static Map<String, Object> cond(String campo, String op, Object valor) {
        return Map.of("campo", campo, "op", op, "valor", valor);
    }

    @Test
    void semCondicaoSempreAtendida() {
        assertThat(CondicaoDeFluxo.avaliar(null, comValor(null), null)).isEqualTo(Resultado.ATENDIDA);
    }

    @Test
    void valorEscolheEntreAsDuasArestasDoParecer() {
        // as duas arestas do V6: >= 500000 vai ao Controle Interno; < 500000 vai direto ao Gabinete
        var alto = comValor("500000.00");
        var baixo = comValor("499999.99");
        assertThat(CondicaoDeFluxo.avaliar(cond("valor", ">=", 500000), alto, null)).isEqualTo(Resultado.ATENDIDA);
        assertThat(CondicaoDeFluxo.avaliar(cond("valor", "<", 500000), alto, null)).isEqualTo(Resultado.NAO_ATENDIDA);
        assertThat(CondicaoDeFluxo.avaliar(cond("valor", ">=", 500000), baixo, null)).isEqualTo(Resultado.NAO_ATENDIDA);
        assertThat(CondicaoDeFluxo.avaliar(cond("valor", "<", 500000), baixo, null)).isEqualTo(Resultado.ATENDIDA);
    }

    @Test
    void semValorNoProcessoAscondicaoDeValorFicaIndeterminada() {
        assertThat(CondicaoDeFluxo.avaliar(cond("valor", ">=", 500000), comValor(null), null))
                .isEqualTo(Resultado.INDETERMINADA);
    }

    @Test
    void vermelhoBarraOEnfileiramento() {
        var enfileirar = cond("risco", "!=", "VERMELHO");
        var verde = new AvaliacaoDeRisco(NivelRisco.VERDE, List.of());
        var amarelo = new AvaliacaoDeRisco(NivelRisco.AMARELO, List.of());
        var vermelho = new AvaliacaoDeRisco(NivelRisco.VERMELHO, List.of());
        assertThat(CondicaoDeFluxo.avaliar(enfileirar, comValor(null), verde)).isEqualTo(Resultado.ATENDIDA);
        assertThat(CondicaoDeFluxo.avaliar(enfileirar, comValor(null), amarelo)).isEqualTo(Resultado.ATENDIDA);
        assertThat(CondicaoDeFluxo.avaliar(enfileirar, comValor(null), vermelho)).isEqualTo(Resultado.NAO_ATENDIDA);
    }

    @Test
    void campoOuOperadorDesconhecidoNuncaLibera() {
        assertThat(CondicaoDeFluxo.avaliar(cond("cor", "==", "azul"), comValor("1"), null)).isEqualTo(Resultado.INDETERMINADA);
        assertThat(CondicaoDeFluxo.avaliar(cond("valor", "~", 1), comValor("1"), null)).isEqualTo(Resultado.INDETERMINADA);
    }
}
