package br.com.aetos.sig.dashboard;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DashboardServiceFaixasTest {

    @Test
    void acumuladosViramFaixasSeparadasSemContarDuasVezes() {
        // 2 ate 30 dias; 5 ate 60 (entre elas, 3 de 31 a 60); 9 ate 90 (4 de 61 a 90)
        DashboardDto.RiscoParalisacao r = DashboardService.faixas(2, 5, 9, 1);

        assertThat(r.ate30Dias()).isEqualTo(2);
        assertThat(r.de31a60Dias()).isEqualTo(3);
        assertThat(r.de61a90Dias()).isEqualTo(4);
        assertThat(r.total()).isEqualTo(9);
        assertThat(r.vencidosSemEncerramento()).isEqualTo(1);
        assertThat(r.ate30Dias() + r.de31a60Dias() + r.de61a90Dias()).isEqualTo(r.total());
    }

    @Test
    void semContratosTodasAsFaixasSaoZero() {
        DashboardDto.RiscoParalisacao r = DashboardService.faixas(0, 0, 0, 0);

        assertThat(r.ate30Dias()).isZero();
        assertThat(r.de31a60Dias()).isZero();
        assertThat(r.de61a90Dias()).isZero();
        assertThat(r.total()).isZero();
    }
}
