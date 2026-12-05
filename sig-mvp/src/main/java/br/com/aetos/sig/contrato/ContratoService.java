package br.com.aetos.sig.contrato;

import br.com.aetos.sig.contrato.Contrato.Status;
import br.com.aetos.sig.contrato.Contrato.TipoObjeto;
import br.com.aetos.sig.shared.error.ConflitoException;
import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import br.com.aetos.sig.shared.error.RegraNegocioException;
import br.com.aetos.sig.shared.tenant.TenantContext;
import br.com.aetos.sig.shared.tenant.TenantParametros;
import br.com.aetos.sig.shared.tenant.TenantParametrosRepository;
import br.com.aetos.sig.shared.web.PaginaResponse;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Regras de negocio dos contratos. O service responde ANTES do banco com mensagens claras (422);
 * a trigger fn_aditivo_aplicar e as CHECK constraints continuam como ultima barreira.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ContratoService {

    private final ContratoRepository contratos;
    private final AditivoContratoRepository aditivos;
    private final TenantParametrosRepository parametros;
    private final EntityManager em;
    private final Clock clock;
    private final br.com.aetos.sig.secretaria.EscopoSecretaria escopo;
    private final br.com.aetos.sig.secretaria.SecretariaRepository secretarias;
    private final br.com.aetos.sig.processo.ProcessoRepository processos;

    // ------------------------------------------------------------------ contratos

    @Transactional
    public ContratoDto.Resposta criar(ContratoDto.Criar r) {
        if (r.vigenciaFimOriginal().isBefore(r.vigenciaInicio())) {
            throw RegraNegocioException.of("VIGENCIA_INVALIDA", "A vigencia final nao pode ser anterior a inicial");
        }
        if (contratos.existsByNumeroAndAno(r.numero(), r.ano().shortValue())) {
            throw new ConflitoException("Ja existe o contrato " + r.numero() + "/" + r.ano());
        }

        LocalDate vigenciaMaximaLegal = null;
        if (r.tipoObjeto() == TipoObjeto.SERVICO_CONTINUO) {
            // Lei 14.133/21: art. 106 (ate 5 anos) e art. 107 (prorrogavel ate 10 anos)
            if (r.vigenciaFimOriginal().isAfter(r.vigenciaInicio().plusYears(5))) {
                throw RegraNegocioException.of("PRAZO_ACIMA_DO_LIMITE",
                        "Servico continuo tem vigencia inicial de no maximo 5 anos (Lei 14.133/21, art. 106)");
            }
            vigenciaMaximaLegal = r.vigenciaInicio().plusYears(10);
        }

        escopo.codigoRestrito().ifPresent(propria -> {
            if (!propria.equalsIgnoreCase(r.secretariaCodigo())) {
                throw new org.springframework.security.access.AccessDeniedException(
                        "Você só pode cadastrar contratos da sua própria secretaria");
            }
        });

        TenantParametros p = parametros.buscar(TenantContext.require());

        Contrato c = new Contrato();
        c.setNumero(r.numero());
        c.setAno(r.ano().shortValue());
        c.setProcessoNumero(r.processoNumero());
        c.setModalidade(r.modalidade());
        c.setObjeto(r.objeto());
        c.setTipoObjeto(r.tipoObjeto());
        c.setMaoDeObraDedicada(r.maoDeObraDedicada());
        c.setSecretariaCodigo(r.secretariaCodigo());
        c.setSecretariaNome(r.secretariaNome());
        secretarias.findByCodigoIgnoreCase(r.secretariaCodigo()).ifPresent(sec -> c.setSecretariaId(sec.getId()));
        c.setFornecedorCnpj(r.fornecedorCnpj());
        c.setFornecedorRazaoSocial(r.fornecedorRazaoSocial());
        c.setValorInicial(r.valorInicial());
        // limite congelado na assinatura: mudanca futura de parametro nao altera contrato existente
        c.setLimiteAcrescimoPct(p.limiteAditivo(r.tipoObjeto() == TipoObjeto.REFORMA_EDIFICIO_EQUIPAMENTO));
        c.setDataAssinatura(r.dataAssinatura());
        c.setVigenciaInicio(r.vigenciaInicio());
        c.setVigenciaFimOriginal(r.vigenciaFimOriginal());
        c.setVigenciaMaximaLegal(vigenciaMaximaLegal);
        c.setGestorUsuario(r.gestorUsuario());
        c.setFiscalUsuario(r.fiscalUsuario());
        c.setPncpId(r.pncpId());

        return ContratoDto.Resposta.de(contratos.saveAndFlush(c), hoje());
    }

    public ContratoDto.Resposta buscar(UUID id) {
        return ContratoDto.Resposta.de(carregar(id), hoje());
    }

    public PaginaResponse<ContratoDto.Resposta> listar(Status status, String secretariaCodigo, Pageable pageable) {
        Specification<Contrato> filtro = (root, query, cb) -> cb.conjunction();
        filtro = filtro.and(daSecretariaDoUsuario());
        if (status != null) {
            filtro = filtro.and((root, query, cb) -> cb.equal(root.get("status"), status));
        }
        if (secretariaCodigo != null && !secretariaCodigo.isBlank()) {
            filtro = filtro.and((root, query, cb) -> cb.equal(root.get("secretariaCodigo"), secretariaCodigo));
        }
        LocalDate hoje = hoje();
        return PaginaResponse.de(contratos.findAll(filtro, pageable), c -> ContratoDto.Resposta.de(c, hoje));
    }

    /** Dashboard do prefeito: quantos contratos vigentes vencem em ate 30, 60 e 90 dias. */
    public ContratoDto.Alertas alertas() {
        LocalDate hoje = hoje();
        if (escopo.codigoRestrito().isPresent()) {
            // usuario de secretaria: as mesmas faixas, mas so com os contratos da propria secretaria
            return new ContratoDto.Alertas(hoje,
                    contarVigentes(hoje, hoje.plusDays(30)), contarVigentes(hoje, hoje.plusDays(60)),
                    contarVigentes(hoje, hoje.plusDays(90)), contarVencidos(hoje));
        }
        return new ContratoDto.Alertas(
                hoje,
                contratos.countByStatusAndVigenciaFimAtualBetween(Status.VIGENTE, hoje, hoje.plusDays(30)),
                contratos.countByStatusAndVigenciaFimAtualBetween(Status.VIGENTE, hoje, hoje.plusDays(60)),
                contratos.countByStatusAndVigenciaFimAtualBetween(Status.VIGENTE, hoje, hoje.plusDays(90)),
                contratos.countByStatusAndVigenciaFimAtualBefore(Status.VIGENTE, hoje));
    }

    /**
     * Radar do gestor: contratos vigentes que pedem acao (vencimento em 90 dias, aditivos perto do limite legal ou sem
     * fiscal). Usuario de secretaria ve so os da propria. O resumo conta todos; a lista traz os mais urgentes.
     */
    public ContratoDto.Radar radar() {
        LocalDate hoje = hoje();
        List<ContratoDto.RadarItem> todos = contratos
                .findAll(daSecretariaDoUsuario().and((root, q, cb) -> cb.equal(root.get("status"), Status.VIGENTE)))
                .stream()
                .map(c -> RadarContratos.classificar(c, hoje))
                .flatMap(java.util.Optional::stream)
                .sorted(RadarContratos.MAIS_URGENTE_PRIMEIRO)
                .toList();
        List<ContratoDto.RadarItem> itens = todos.stream().limit(RadarContratos.LIMITE_ITENS)
                .map(i -> i.comProcesso(processos.findFirstByContratoIdOrderByCreatedAtDesc(i.id())
                        .map(br.com.aetos.sig.processo.Processo::getId).orElse(null)))
                .toList();
        return new ContratoDto.Radar(hoje, RadarContratos.resumir(todos), itens, todos.size() > itens.size());
    }

    private long contarVigentes(LocalDate de, LocalDate ate) {
        return contratos.count(daSecretariaDoUsuario().and((root, q, cb) -> cb.and(
                cb.equal(root.get("status"), Status.VIGENTE), cb.between(root.<LocalDate>get("vigenciaFimAtual"), de, ate))));
    }

    private long contarVencidos(LocalDate hoje) {
        return contratos.count(daSecretariaDoUsuario().and((root, q, cb) -> cb.and(
                cb.equal(root.get("status"), Status.VIGENTE), cb.lessThan(root.<LocalDate>get("vigenciaFimAtual"), hoje))));
    }

    // ------------------------------------------------------------------ aditivos

    public List<ContratoDto.AditivoResposta> listarAditivos(UUID contratoId) {
        Contrato c = carregar(contratoId);
        LocalDate hoje = hoje();
        return aditivos.findByContratoIdOrderByNumeroAditivo(contratoId).stream()
                .map(a -> ContratoDto.AditivoResposta.de(a, c, hoje))
                .toList();
    }

    /**
     * Valida e registra um aditivo. O contrato e lido com SELECT ... FOR UPDATE, entao a soma dos
     * acrescimos conferida aqui e a que a trigger vai conferir: duas requisicoes simultaneas na
     * mesma obra se enfileiram.
     */
    @Transactional
    public ContratoDto.AditivoResposta registrarAditivo(UUID contratoId, ContratoDto.AditivoCriar r) {
        Contrato c = contratos.findByIdParaAtualizar(contratoId)
                .filter(this::daSecretariaPermitida)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Contrato", contratoId));
        boolean efetivar = r.efetivar() == null || r.efetivar();

        if (c.getStatus() != Status.VIGENTE) {
            throw RegraNegocioException.of("CONTRATO_NAO_VIGENTE",
                    "Aditivos so podem ser feitos em contrato vigente (situacao atual: " + c.getStatus() + ")");
        }
        if (efetivar && c.getVigenciaFimAtual().isBefore(hoje())) {
            throw RegraNegocioException.of("CONTRATO_VENCIDO",
                    "O aditivo deve ser formalizado durante a vigencia; este contrato terminou em "
                            + c.getVigenciaFimAtual());
        }
        validarPorTipo(c, r, efetivar);

        short numero = (short) ((aditivos.maiorNumero(c.getId()) == null ? 0 : aditivos.maiorNumero(c.getId())) + 1);

        AditivoContrato a = new AditivoContrato();
        a.setContrato(c);
        a.setNumeroAditivo(numero);
        a.setTipo(r.tipo());
        a.setStatus(efetivar ? AditivoContrato.Status.VIGENTE : AditivoContrato.Status.RASCUNHO);
        a.setValorVariacao(r.valorVariacao() == null ? BigDecimal.ZERO : r.valorVariacao());
        a.setNovaVigenciaFim(r.novaVigenciaFim());
        a.setDataAssinatura(r.dataAssinatura());
        a.setJustificativa(r.justificativa());
        a.setBaseLegal(r.baseLegal());

        // Se a trigger discordar (corrida, regra nova no banco), a excecao sobe e o handler responde 422.
        aditivos.saveAndFlush(a);
        em.refresh(c);   // a trigger alterou valor_atual, acrescimo_acumulado e vigencia_fim_atual
        em.refresh(a);   // e preencheu vigencia_fim_anterior
        return ContratoDto.AditivoResposta.de(a, c, hoje());
    }

    private void validarPorTipo(Contrato c, ContratoDto.AditivoCriar r, boolean efetivar) {
        BigDecimal valor = r.valorVariacao();
        switch (r.tipo()) {
            case ACRESCIMO -> {
                exigirValorPositivo(valor, "acrescimo");
                if (efetivar && !c.comportaAcrescimo(valor)) {
                    throw new RegraNegocioException("LIMITE_ADITIVO_EXCEDIDO",
                            "O acrescimo ultrapassa o limite de " + c.getLimiteAcrescimoPct().stripTrailingZeros().toPlainString()
                                    + "% do valor inicial (Lei 14.133/21, art. 125)",
                            Map.of("limiteAcrescimo", c.limiteAcrescimoValor(),
                                    "acrescimoAcumulado", c.getAcrescimoAcumulado(),
                                    "saldoDisponivel", c.saldoAcrescimo(),
                                    "solicitado", valor));
                }
            }
            case SUPRESSAO -> {
                exigirValorPositivo(valor, "supressao");
                if (valor.compareTo(c.getValorAtual()) > 0) {
                    throw RegraNegocioException.of("SUPRESSAO_MAIOR_QUE_O_CONTRATO",
                            "A supressao nao pode superar o valor atual do contrato (" + c.getValorAtual() + ")");
                }
            }
            case REEQUILIBRIO -> exigirValorPositivo(valor, "reequilibrio");
            case PRORROGACAO -> {
                LocalDate nova = r.novaVigenciaFim();
                if (nova == null) {
                    throw RegraNegocioException.of("VIGENCIA_OBRIGATORIA", "Informe a nova data final da vigencia");
                }
                if (!nova.isAfter(c.getVigenciaFimAtual())) {
                    throw RegraNegocioException.of("PRORROGACAO_INVALIDA",
                            "A nova vigencia deve ser posterior a atual (" + c.getVigenciaFimAtual() + ")");
                }
                if (c.getVigenciaMaximaLegal() != null && nova.isAfter(c.getVigenciaMaximaLegal())) {
                    throw RegraNegocioException.of("VIGENCIA_MAXIMA_EXCEDIDA",
                            "A prorrogacao ultrapassa a vigencia maxima legal (" + c.getVigenciaMaximaLegal()
                                    + ", Lei 14.133/21, arts. 106 e 107)");
                }
            }
        }
    }

    private static void exigirValorPositivo(BigDecimal valor, String tipo) {
        if (valor == null || valor.signum() <= 0) {
            throw RegraNegocioException.of("VALOR_OBRIGATORIO", "Informe um valor maior que zero para o " + tipo);
        }
    }

    // ------------------------------------------------------------------ apoio

    private Contrato carregar(UUID id) {
        // contrato de outra secretaria some para o usuario de secretaria (404, sem revelar que existe)
        return contratos.findById(id).filter(this::daSecretariaPermitida)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Contrato", id));
    }

    private boolean daSecretariaPermitida(Contrato c) {
        return escopo.codigoRestrito().map(propria -> propria.equalsIgnoreCase(c.getSecretariaCodigo())).orElse(true);
    }

    /** Filtro de secretaria do usuario logado: sem limite para o PREFEITO e demais papeis do municipio. */
    private Specification<Contrato> daSecretariaDoUsuario() {
        return escopo.codigoRestrito()
                .<Specification<Contrato>>map(propria -> (root, q, cb) -> cb.equal(cb.lower(root.get("secretariaCodigo")), propria.toLowerCase()))
                .orElse((root, q, cb) -> cb.conjunction());
    }

    private LocalDate hoje() {
        return LocalDate.now(clock);
    }
}
