package br.com.aetos.sig.contrato;

import br.com.aetos.sig.contrato.ComprovanteTerceirizada.Status;
import br.com.aetos.sig.contrato.ComprovanteTerceirizada.TipoComprovante;
import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import br.com.aetos.sig.shared.error.RegraNegocioException;
import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import br.com.aetos.sig.shared.tenant.TenantContext;
import br.com.aetos.sig.shared.tenant.TenantParametros.ModoBloqueio;
import br.com.aetos.sig.shared.tenant.TenantParametrosRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Comprovacao trabalhista das terceirizadas (Lei 14.133/21, art. 121, par. 3): GFIP, INSS e FGTS
 * de cada competencia precisam estar VALIDADO para a nota fiscal seguir para liquidacao.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ComprovanteService {

    private final ComprovanteRepository comprovantes;
    private final ContratoRepository contratos;
    private final TenantParametrosRepository parametros;
    private final Clock clock;
    private final br.com.aetos.sig.secretaria.EscopoSecretaria escopo;

    /** Cria (de forma idempotente) as 3 pendencias da competencia; o job mensal chama o mesmo metodo. */
    @Transactional
    public List<ComprovanteDto.Resposta> gerarPendencias(UUID contratoId, YearMonth competencia,
                                                         UsuarioAutenticado usuario) {
        Contrato c = contratoParaComprovacao(contratoId, competencia, usuario);
        return Arrays.stream(TipoComprovante.values())
                .map(tipo -> obterOuCriar(c, competencia, tipo))
                .map(ComprovanteDto.Resposta::de)
                .toList();
    }

    /**
     * Envio (ou reenvio apos rejeicao) de um documento. Regras antes de tocar no banco:
     * contrato vigente, com mao de obra dedicada, competencia dentro da vigencia e nao futura,
     * e - para usuario de empresa - contrato da propria empresa.
     */
    @Transactional
    public ComprovanteDto.Resposta enviar(UUID contratoId, YearMonth competencia, TipoComprovante tipo,
                                          ComprovanteDto.Enviar r, UsuarioAutenticado usuario) {
        Contrato c = contratoParaComprovacao(contratoId, competencia, usuario);
        ComprovanteTerceirizada k = obterOuCriar(c, competencia, tipo);

        k.setNumeroDocumento(r.numeroDocumento());
        k.setValorRecolhido(r.valorRecolhido());
        k.setQtdColaboradores(r.qtdColaboradores());
        k.registrarEnvio(r.arquivoUri(), r.arquivoNome(), r.arquivoHashSha256().toLowerCase(),
                usuario.username(), agora());   // ConflitoException (409) se ja estiver VALIDADO
        return ComprovanteDto.Resposta.de(comprovantes.saveAndFlush(k));
    }

    @Transactional
    public ComprovanteDto.Resposta validar(UUID id, UsuarioAutenticado usuario) {
        ComprovanteTerceirizada k = carregar(id);
        exigirFiscalDesignado(k, usuario);
        k.validar(usuario.username(), agora());
        return ComprovanteDto.Resposta.de(comprovantes.saveAndFlush(k));
    }

    @Transactional
    public ComprovanteDto.Resposta rejeitar(UUID id, String motivo, UsuarioAutenticado usuario) {
        ComprovanteTerceirizada k = carregar(id);
        exigirFiscalDesignado(k, usuario);
        k.rejeitar(usuario.username(), motivo, agora());
        return ComprovanteDto.Resposta.de(comprovantes.saveAndFlush(k));
    }

    public List<ComprovanteDto.Resposta> consultar(UUID contratoId, YearMonth competencia, UsuarioAutenticado usuario) {
        Contrato c = carregarContrato(contratoId, usuario);
        return comprovantes.findByContratoIdAndCompetenciaOrderByTipoComprovante(c.getId(), competencia.atDay(1))
                .stream().map(ComprovanteDto.Resposta::de).toList();
    }

    /** Um comprovante com o contrato a que pertence. Empresa terceirizada so le os do proprio CNPJ. */
    public ComprovanteDto.Detalhe detalhar(UUID id, UsuarioAutenticado usuario) {
        ComprovanteTerceirizada k = carregar(id);
        Contrato c = carregarContrato(k.getContrato().getId(), usuario);
        return new ComprovanteDto.Detalhe(ComprovanteDto.Resposta.de(k), c.getNumero(), c.getAno(), c.getObjeto(),
                c.getFornecedorRazaoSocial(), c.getFornecedorCnpj());
    }

    /** A nota fiscal desta competencia pode seguir para liquidacao? (consumido pelo financeiro) */
    public ComprovanteDto.Liberacao liberacao(UUID contratoId, YearMonth competencia, UsuarioAutenticado usuario) {
        Contrato c = carregarContrato(contratoId, usuario);
        ModoBloqueio modo = parametros.buscar(TenantContext.require()).modoBloqueioPagamento();

        if (!c.exigeComprovacaoTrabalhista()) {
            return new ComprovanteDto.Liberacao(c.getId(), competencia, true, modo, List.of(),
                    "Contrato sem mao de obra dedicada: comprovacao nao exigida");
        }
        List<ComprovanteTerceirizada> existentes = comprovantes
                .findByContratoIdAndCompetenciaOrderByTipoComprovante(c.getId(), competencia.atDay(1));
        // documento que nem foi gerado conta como pendente (falha fechada)
        List<TipoComprovante> pendentes = Arrays.stream(TipoComprovante.values())
                .filter(tipo -> existentes.stream()
                        .noneMatch(k -> k.getTipoComprovante() == tipo && k.getStatus() == Status.VALIDADO))
                .toList();

        if (pendentes.isEmpty()) {
            return new ComprovanteDto.Liberacao(c.getId(), competencia, true, modo, pendentes,
                    "GFIP, INSS e FGTS validados");
        }
        boolean liberada = modo == ModoBloqueio.ALERTA;
        String motivo = liberada
                ? "Pendencias na comprovacao trabalhista; municipio opera em modo ALERTA (pagamento nao bloqueado)"
                : "Pagamento bloqueado ate a validacao dos comprovantes pendentes";
        return new ComprovanteDto.Liberacao(c.getId(), competencia, liberada, modo, pendentes, motivo);
    }

    // ------------------------------------------------------------------ regras

    private Contrato contratoParaComprovacao(UUID contratoId, YearMonth competencia, UsuarioAutenticado usuario) {
        Contrato c = carregarContrato(contratoId, usuario);

        if (c.getStatus() != Contrato.Status.VIGENTE) {
            throw RegraNegocioException.of("CONTRATO_NAO_VIGENTE",
                    "O contrato nao esta vigente (situacao atual: " + c.getStatus() + ")");
        }
        if (!c.exigeComprovacaoTrabalhista()) {
            throw RegraNegocioException.of("CONTRATO_SEM_MAO_DE_OBRA_DEDICADA",
                    "Este contrato nao exige comprovacao trabalhista");
        }
        if (competencia.isAfter(YearMonth.now(clock))) {
            throw RegraNegocioException.of("COMPETENCIA_FUTURA", "A competencia " + competencia + " ainda nao comecou");
        }
        if (competencia.isBefore(YearMonth.from(c.getVigenciaInicio()))
                || competencia.isAfter(YearMonth.from(c.getVigenciaFimAtual()))) {
            throw RegraNegocioException.of("COMPETENCIA_FORA_DA_VIGENCIA",
                    "A competencia " + competencia + " esta fora da vigencia do contrato ("
                            + c.getVigenciaInicio() + " a " + c.getVigenciaFimAtual() + ")");
        }
        return c;
    }

    /** Usuario de empresa terceirizada so acessa contratos do proprio CNPJ (o tenant ja foi isolado pelo RLS). */
    private Contrato carregarContrato(UUID contratoId, UsuarioAutenticado usuario) {
        Contrato c = contratos.findById(contratoId)
                .filter(x -> escopo.codigoRestrito().map(propria -> propria.equalsIgnoreCase(x.getSecretariaCodigo())).orElse(true))
                .orElseThrow(() -> new RecursoNaoEncontradoException("Contrato", contratoId));
        if (usuario.temPapel(UsuarioAutenticado.TERCEIRIZADA)
                && !c.getFornecedorCnpj().equals(usuario.fornecedorCnpj())) {
            throw new AccessDeniedException("Este contrato pertence a outra empresa");
        }
        return c;
    }

    /** Art. 117: so o fiscal designado atesta; e quem enviou o documento nao pode valida-lo. */
    private void exigirFiscalDesignado(ComprovanteTerceirizada k, UsuarioAutenticado usuario) {
        String fiscal = k.getContrato().getFiscalUsuario();
        if (fiscal == null) {
            throw RegraNegocioException.of("CONTRATO_SEM_FISCAL",
                    "Designe o fiscal do contrato antes de validar comprovantes");
        }
        if (!fiscal.equals(usuario.username())) {
            throw new AccessDeniedException("Somente o fiscal designado do contrato pode validar ou rejeitar");
        }
        if (usuario.username().equals(k.getEnviadoPor())) {
            throw new AccessDeniedException("Segregacao de funcoes: quem enviou o documento nao pode valida-lo");
        }
    }

    private ComprovanteTerceirizada obterOuCriar(Contrato c, YearMonth competencia, TipoComprovante tipo) {
        return comprovantes
                .findByContratoIdAndCompetenciaAndTipoComprovante(c.getId(), competencia.atDay(1), tipo)
                .orElseGet(() -> {
                    ComprovanteTerceirizada novo = new ComprovanteTerceirizada();
                    novo.setContrato(c);
                    novo.setCompetencia(competencia.atDay(1));
                    novo.setTipoComprovante(tipo);
                    return comprovantes.saveAndFlush(novo);
                });
    }

    private ComprovanteTerceirizada carregar(UUID id) {
        return comprovantes.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Comprovante", id));
    }

    private Instant agora() {
        return Instant.now(clock);
    }
}
