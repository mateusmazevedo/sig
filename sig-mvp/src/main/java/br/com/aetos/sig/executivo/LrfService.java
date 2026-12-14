package br.com.aetos.sig.executivo;

import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import br.com.aetos.sig.shared.tenant.TenantContext;
import br.com.aetos.sig.shared.tenant.TenantParametros;
import br.com.aetos.sig.shared.tenant.TenantParametrosRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

/** Indicador de LRF do Painel do Prefeito: RCL x despesa com pessoal da ultima apuracao do municipio. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LrfService {

    private static final BigDecimal CEM = BigDecimal.valueOf(100);

    private final LrfApuracaoRepository apuracoes;
    private final TenantParametrosRepository parametros;

    public LrfDto.Resumo resumo() {
        return resumoSeHouver().orElseThrow(() -> new RecursoNaoEncontradoException(
                "Ainda nao ha apuracao da LRF para este municipio"));
    }

    /**
     * Sem excecao quando nao ha apuracao: quem chama dentro de outra transacao (modulo fiscal) nao pode tomar um
     * rollback-only por causa de um dado que e opcional para ele.
     */
    public Optional<LrfDto.Resumo> resumoSeHouver() {
        return apuracoes.findFirstByOrderByCompetenciaDesc().map(this::montar);
    }

    private LrfDto.Resumo montar(LrfApuracaoMensal a) {
        TenantParametros p = parametros.buscar(TenantContext.require());

        // mesma conta da coluna gerada do banco: round(despesa / rcl * 100, 2)
        BigDecimal percentual = a.getDespesaPessoal12m().multiply(CEM)
                .divide(a.getRcl12m(), 2, RoundingMode.HALF_UP);
        BigDecimal tetoEmReais = a.getRcl12m().multiply(p.limiteLrfPessoalPct()).divide(CEM, 2, RoundingMode.HALF_UP);

        return new LrfDto.Resumo(
                a.getCompetencia(),
                percentual,
                p.limiteLrfPessoalPct(),
                p.lrfAlertaPct(),
                p.lrfPrudencialPct(),
                NivelLrf.classificar(percentual, p.limiteLrfPessoalPct(), p.lrfAlertaPct(), p.lrfPrudencialPct()),
                a.getRcl12m(),
                a.getDespesaPessoal12m(),
                tetoEmReais.subtract(a.getDespesaPessoal12m()));
    }

    /** Historico mensal (mais antigo primeiro), ate 12 meses. Percentual = despesa com pessoal / RCL, em %. */
    public java.util.List<LrfDto.Ponto> historico(int meses) {
        int n = Math.max(1, Math.min(12, meses));
        java.util.List<LrfApuracaoMensal> recentes = apuracoes.findTop12ByOrderByCompetenciaDesc();
        java.util.List<LrfApuracaoMensal> ultimos = recentes.subList(0, Math.min(n, recentes.size()));
        java.util.List<LrfDto.Ponto> pontos = new java.util.ArrayList<>();
        for (int i = ultimos.size() - 1; i >= 0; i--) {
            LrfApuracaoMensal a = ultimos.get(i);
            BigDecimal pct = a.getRcl12m().signum() > 0
                    ? a.getDespesaPessoal12m().multiply(BigDecimal.valueOf(100)).divide(a.getRcl12m(), 2, java.math.RoundingMode.HALF_UP)
                    : null;
            pontos.add(new LrfDto.Ponto(a.getCompetencia(), pct));
        }
        return pontos;
    }
}
