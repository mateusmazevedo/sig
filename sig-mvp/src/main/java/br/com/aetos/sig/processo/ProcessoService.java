package br.com.aetos.sig.processo;

import br.com.aetos.sig.auth.Usuario;
import br.com.aetos.sig.auth.UsuarioRepository;
import br.com.aetos.sig.risco.AvaliacaoDeRisco;
import br.com.aetos.sig.risco.EscudoDeRiscoService;
import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import br.com.aetos.sig.shared.error.RegraNegocioException;
import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import br.com.aetos.sig.shared.web.PaginaResponse;
import jakarta.persistence.EntityManager;
import org.springframework.data.domain.Pageable;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Tramitacao de processos (Fase A do Pilar 3).
 *
 * Divisao de responsabilidades, de proposito:
 *  - o SERVICE escolhe a aresta do fluxo, confere o papel de quem pede e FORMULA o pedido
 *    (status_atual + acao_pendente + ator_pendente);
 *  - o BANCO decide: a trigger fn_processo_guarda recusa (SQLSTATE 23514, que o ApiExceptionHandler responde
 *    como 422) qualquer transicao que nao exista em fluxo_transicao, grava a movimentacao e reinicia o
 *    relogio da mesa. Se o service errar ou for contornado, o banco continua barrando.
 *
 * FASE B: a "condicao" da aresta (valor, risco) e avaliada aqui, em Java (ver CondicaoDeFluxo). Ela escolhe
 * o destino quando uma acao tem mais de um (EMITIR_PARECER por valor) e barra a aresta quando o Escudo de
 * Risco diz VERMELHO (ENFILEIRAR). Dado que falta (processo sem valor) deixa a condicao INDETERMINADA: o
 * service recusa, nunca escolhe as cegas.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProcessoService {

    private final ProcessoRepository processos;
    private final FluxoTransicaoRepository fluxos;
    private final ProcessoMovimentacaoRepository movimentacoes;
    private final UsuarioRepository usuarios;
    private final EntityManager em;
    private final Clock clock;
    private final EscudoDeRiscoService escudo;
    private final br.com.aetos.sig.auditoria.AuditoriaService auditoria;

    /** Acoes que exigem um motivo por escrito (vai para o historico imutavel). */
    public static final java.util.Set<String> ACOES_COM_MOTIVO = java.util.Set.of("DEVOLVER");
    static final int MOTIVO_MAX = 500;

    /** Listagem paginada do painel de processos. Filtros nulos ou vazios nao restringem. */
    public PaginaResponse<ProcessoDto.Resumo> listar(String tipo, String status, Pageable pageable) {
        String t = tipo == null ? "" : tipo.trim();
        String s = status == null ? "" : status.trim();
        return PaginaResponse.de(processos.listar(t, s, pageable), ProcessoDto.Resumo::de);
    }

    /** Abre um processo no status e na mesa informados (normalmente os de abertura do fluxo do tipo). */
    @Transactional
    public Processo abrir(String numero, String tipo, String assunto, Processo.Prioridade prioridade,
                          String statusInicial, String mesaInicial) {
        if (processos.existsByNumero(numero)) {
            throw RegraNegocioException.of("PROCESSO_DUPLICADO", "Ja existe um processo com o numero " + numero);
        }
        Processo p = new Processo();
        p.setNumero(numero);
        p.setTipo(tipo);
        p.setAssunto(assunto);
        p.setPrioridade(prioridade == null ? Processo.Prioridade.NORMAL : prioridade);
        p.setMesaAtual(mesaInicial);
        p.iniciarEm(statusInicial);
        Processo salvo = processos.saveAndFlush(p);
        em.refresh(salvo);   // entrou_na_mesa_em vem do banco
        return salvo;
    }

    /**
     * Executa a acao no processo. So tenta atualizar status_atual e a acao; a validacao fisica e a trigger.
     *
     * @throws RecursoNaoEncontradoException processo inexistente (ou de outro municipio: 404, nunca 403)
     * @throws RegraNegocioException         422: a acao nao existe a partir do status atual, ou e ambigua
     * @throws AccessDeniedException         403: o usuario nao tem o papel exigido pela aresta
     */
    @Transactional
    public Processo tramitar(UUID processoId, String acao) {
        return tramitar(processoId, acao, null);
    }

    /** Igual a {@link #tramitar(UUID, String)}, com o motivo por escrito (obrigatorio em {@link #ACOES_COM_MOTIVO}). */
    @Transactional
    public Processo tramitar(UUID processoId, String acao, String motivo) {
        String motivoLimpo = motivo == null || motivo.isBlank() ? null : motivo.strip();
        if (ACOES_COM_MOTIVO.contains(acao) && motivoLimpo == null) {
            throw RegraNegocioException.of("MOTIVO_OBRIGATORIO", "A acao " + acao + " exige um motivo por escrito");
        }
        if (motivoLimpo != null && motivoLimpo.length() > MOTIVO_MAX) {
            throw RegraNegocioException.of("MOTIVO_LONGO", "O motivo pode ter no maximo " + MOTIVO_MAX + " caracteres");
        }

        Processo p = processos.findByIdParaAtualizar(processoId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Processo", processoId));

        FluxoTransicao aresta = escolherAresta(p, acao);
        UsuarioAutenticado ator = usuarioAtual();
        conferirPapel(aresta, ator);

        String deStatus = p.getStatusAtual();
        p.solicitarTramitacao(aresta.getProximoStatus(), acao, ator == null ? null : ator.id(), motivoLimpo);
        processos.saveAndFlush(p);   // a trigger valida AQUI: se discordar, a excecao sobe como 422
        em.refresh(p);               // a trigger mudou mesa, relogio, prazo e limpou a acao
        auditoria.registrar(br.com.aetos.sig.auditoria.AuditoriaService.DESPACHO, "PROCESSO", p.getId(),
                acao + ": " + deStatus + " para " + p.getStatusAtual() + (motivoLimpo == null ? "" : " · motivo: " + motivoLimpo));
        return p;
    }

    /** Uma acao possivel a partir do status atual, ja conferida contra o papel e a condicao. */
    public record AcaoDisponivel(String acao, String proximoStatus, boolean habilitada, String motivoBloqueio) {}

    /**
     * As acoes que o usuario logado pode pedir agora neste processo (arestas do fluxo efetivo a partir do
     * status atual, com o papel exigido). Uma acao barrada pelo Escudo continua na lista, DESABILITADA e com
     * o motivo: a tela mostra o cadeado em vez de esconder a opcao.
     */
    public List<AcaoDisponivel> acoesDisponiveis(Processo p, AvaliacaoDeRisco risco, Set<String> papeis) {
        boolean master = papeis.contains(UsuarioAutenticado.MASTER);
        List<AcaoDisponivel> acoes = new ArrayList<>();
        for (FluxoTransicao f : arestasEfetivas(p).stream().filter(f -> f.getStatusAtual().equals(p.getStatusAtual())).toList()) {
            boolean papelOk = f.getPapelExigido() == null || master || papeis.contains(f.getPapelExigido());
            if (!papelOk) continue;
            var r = CondicaoDeFluxo.avaliar(f.getCondicao(), p, risco);
            // aresta irma escolhida por valor (EMITIR_PARECER): a que nao casa nem aparece
            if (r == CondicaoDeFluxo.Resultado.NAO_ATENDIDA && CondicaoDeFluxo.campo(f.getCondicao()).filter("valor"::equals).isPresent()) continue;
            boolean ok = r == CondicaoDeFluxo.Resultado.ATENDIDA;
            acoes.add(new AcaoDisponivel(f.getAcao(), f.getProximoStatus(), ok, ok ? null : motivoDoBloqueio(f, r)));
        }
        return acoes;
    }

    /** Linha do tempo do processo, da primeira passagem a mais recente. */
    public List<ProcessoMovimentacao> historico(UUID processoId) {
        processos.findById(processoId).orElseThrow(() -> new RecursoNaoEncontradoException("Processo", processoId));
        return movimentacoes.findByProcessoIdOrderByCriadoEmAscIdAsc(processoId);
    }

    /**
     * Linha do tempo para a tela: etapas concluidas em ordem cronologica (com quem despachou, a acao e o tempo
     * em cada mesa) e a etapa atual, com o tempo decorrido e o atraso em relacao ao prazo.
     */
    public ProcessoDto.LinhaDoTempo linhaDoTempo(UUID processoId) {
        Processo p = processos.findById(processoId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Processo", processoId));
        List<ProcessoMovimentacao> movs = movimentacoes.findByProcessoIdOrderByCriadoEmAscIdAsc(processoId);

        var ids = movs.stream().map(ProcessoMovimentacao::getAtorUsuarioId).filter(Objects::nonNull).distinct().toList();
        Map<UUID, String> nomes = new HashMap<>();
        usuarios.findAllById(ids).forEach((Usuario u) -> nomes.put(u.getId(), u.getNome()));

        List<ProcessoDto.Etapa> etapas = movs.stream().map(m -> new ProcessoDto.Etapa(
                m.getId(), m.getDeStatus(), m.getMesaAnterior(), m.getAcao(), m.getAtorUsuarioId(),
                m.getAtorUsuarioId() == null ? null : nomes.get(m.getAtorUsuarioId()),
                m.getParaStatus(), m.getMesaNova(), m.getTempoNaMesa().getSeconds(), m.getCriadoEm(), m.getMotivo())).toList();

        Instant agora = clock.instant();
        Instant desde = p.getEntrouNaMesaEm();
        boolean atrasado = p.getPrazoFinal() != null && agora.isAfter(p.getPrazoFinal());
        var atual = new ProcessoDto.EtapaAtual(p.getStatusAtual(), p.getMesaAtual(), desde,
                desde == null ? 0 : Math.max(0, Duration.between(desde, agora).getSeconds()), p.getPrazoFinal(), atrasado);
        return new ProcessoDto.LinhaDoTempo(ProcessoDto.Resumo.de(p), etapas, atual);
    }

    /** Mesma regra da trigger: se o municipio tem fluxo proprio para o tipo, vale so o dele; senao, o padrao. */
    private List<FluxoTransicao> arestasEfetivas(Processo p) {
        boolean fluxoProprio = fluxos.existsByTenantIdAndTipo(p.getTenantId(), p.getTipo());
        return fluxos.findByTipo(p.getTipo()).stream()
                .filter(f -> fluxoProprio ? p.getTenantId().equals(f.getTenantId()) : f.ehPadrao())
                .toList();
    }

    private FluxoTransicao escolherAresta(Processo p, String acao) {
        List<FluxoTransicao> candidatas = arestasEfetivas(p).stream()
                .filter(f -> f.getStatusAtual().equals(p.getStatusAtual()) && f.getAcao().equals(acao))
                .toList();

        if (candidatas.isEmpty()) {
            throw new RegraNegocioException("TRANSICAO_INEXISTENTE",
                    "A acao " + acao + " nao existe a partir do status " + p.getStatusAtual(),
                    Map.of("statusAtual", p.getStatusAtual(), "acao", acao));
        }

        // o risco so e calculado se alguma condicao o consulta
        AvaliacaoDeRisco risco = candidatas.stream().anyMatch(f -> CondicaoDeFluxo.campo(f.getCondicao()).filter("risco"::equals).isPresent())
                ? escudo.avaliar(p) : null;

        List<FluxoTransicao> atendidas = new ArrayList<>();
        FluxoTransicao barrada = null;
        for (FluxoTransicao f : candidatas) {
            var r = CondicaoDeFluxo.avaliar(f.getCondicao(), p, risco);
            if (r == CondicaoDeFluxo.Resultado.ATENDIDA) {
                atendidas.add(f);
            } else if (barrada == null || r == CondicaoDeFluxo.Resultado.INDETERMINADA) {
                barrada = f;
            }
        }

        if (atendidas.size() == 1) return atendidas.get(0);
        if (atendidas.size() > 1) {
            throw new RegraNegocioException("TRANSICAO_AMBIGUA",
                    "A acao " + acao + " leva a mais de um destino a partir de " + p.getStatusAtual() + " e nenhuma condicao decide",
                    Map.of("statusAtual", p.getStatusAtual(), "acao", acao));
        }

        // nenhuma aresta passou: o motivo depende de qual condicao falhou
        var r = CondicaoDeFluxo.avaliar(barrada.getCondicao(), p, risco);
        String codigo = r == CondicaoDeFluxo.Resultado.INDETERMINADA ? "CONDICAO_INDETERMINADA"
                : CondicaoDeFluxo.campo(barrada.getCondicao()).filter("risco"::equals).isPresent() ? "BLOQUEADO_PELO_ESCUDO_DE_RISCO"
                : "CONDICAO_NAO_ATENDIDA";
        throw new RegraNegocioException(codigo, motivoDoBloqueio(barrada, r),
                Map.of("statusAtual", p.getStatusAtual(), "acao", acao));
    }

    private static String motivoDoBloqueio(FluxoTransicao f, CondicaoDeFluxo.Resultado r) {
        if (r == CondicaoDeFluxo.Resultado.INDETERMINADA) {
            return "Faltam dados no processo (valor ou contrato) para decidir esta acao";
        }
        return CondicaoDeFluxo.campo(f.getCondicao()).filter("risco"::equals).isPresent()
                ? "Bloqueado pelo Escudo de Risco: ha um achado vermelho neste processo"
                : "A condicao desta acao nao foi atendida";
    }

    private static void conferirPapel(FluxoTransicao aresta, UsuarioAutenticado ator) {
        String exigido = aresta.getPapelExigido();
        if (exigido == null) return;
        boolean pode = ator != null && (ator.temPapel(exigido) || ator.temPapel(UsuarioAutenticado.MASTER));
        if (!pode) {
            throw new AccessDeniedException("Esta acao exige o perfil " + exigido);
        }
    }

    private static UsuarioAutenticado usuarioAtual() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth instanceof JwtAuthenticationToken jwt ? UsuarioAutenticado.from(jwt.getToken()) : null;
    }
}
