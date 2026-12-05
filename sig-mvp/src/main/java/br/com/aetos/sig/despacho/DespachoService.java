package br.com.aetos.sig.despacho;

import br.com.aetos.sig.contrato.Contrato;
import br.com.aetos.sig.contrato.ContratoRepository;
import br.com.aetos.sig.processo.FluxoTransicao;
import br.com.aetos.sig.processo.FluxoTransicaoRepository;
import br.com.aetos.sig.processo.Processo;
import br.com.aetos.sig.processo.ProcessoRepository;
import br.com.aetos.sig.processo.ProcessoService;
import br.com.aetos.sig.risco.AvaliacaoDeRisco;
import br.com.aetos.sig.risco.EscudoDeRiscoService;
import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Modo Despacho: a fila de decisoes do usuario logado.
 *
 * Um processo esta "aguardando" o usuario quando, no status em que se encontra, o fluxo do municipio tem uma
 * acao DE DESPACHO (ENFILEIRAR = encaminhar, DEVOLVER) cujo papel exigido ele possui. Cada card ja vem com a
 * AvaliacaoDeRisco do Escudo, para o gestor decidir olhando um semaforo e nao uma tabela.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DespachoService {

    /** As acoes que formam um despacho. As demais (ASSINAR, ENVIAR...) tem a sua propria tela. */
    static final Set<String> ACOES_DE_DESPACHO = Set.of("ENFILEIRAR", "DEVOLVER");
    static final int LIMITE_PADRAO = 20;
    static final int LIMITE_MAXIMO = 50;

    private final FluxoTransicaoRepository fluxos;
    private final ProcessoRepository processos;
    private final ContratoRepository contratos;
    private final EscudoDeRiscoService escudo;
    private final ProcessoService processoService;
    private final Clock clock;

    public DespachoDto.Fila fila(Integer limiteSolicitado) {
        int limite = limiteSolicitado == null ? LIMITE_PADRAO : Math.min(Math.max(limiteSolicitado, 1), LIMITE_MAXIMO);
        Set<String> papeis = papeisDoUsuario();
        boolean master = papeis.contains(UsuarioAutenticado.MASTER);

        // fluxo efetivo por tipo (o proprio do municipio, se houver; senao, o padrao) -> statuses que esperam este usuario
        Map<String, List<FluxoTransicao>> porTipo = new LinkedHashMap<>();
        fluxos.findAll().forEach(f -> porTipo.computeIfAbsent(f.getTipo(), t -> new ArrayList<>()).add(f));

        List<Processo> candidatos = new ArrayList<>();
        long total = 0;
        for (var e : porTipo.entrySet()) {
            List<FluxoTransicao> arestas = e.getValue();
            boolean temProprio = arestas.stream().anyMatch(f -> !f.ehPadrao());
            Set<String> statuses = new TreeSet<>();
            for (FluxoTransicao f : arestas) {
                if (temProprio == f.ehPadrao()) continue;   // com fluxo proprio, o padrao nao vale
                boolean papelOk = f.getPapelExigido() == null || master || papeis.contains(f.getPapelExigido());
                if (papelOk && ACOES_DE_DESPACHO.contains(f.getAcao())) statuses.add(f.getStatusAtual());
            }
            if (statuses.isEmpty()) continue;
            total += processos.countByTipoAndStatusAtualIn(e.getKey(), statuses);
            candidatos.addAll(processos.findByTipoAndStatusAtualInOrderByPrazoFinalAscEntrouNaMesaEmAsc(
                    e.getKey(), statuses, PageRequest.of(0, limite)));
        }

        // entre tipos: o prazo mais proximo primeiro (sem prazo por ultimo)
        candidatos.sort(Comparator.comparing(Processo::getPrazoFinal, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Processo::getEntrouNaMesaEm, Comparator.nullsLast(Comparator.naturalOrder())));
        List<Processo> pagina = candidatos.size() > limite ? candidatos.subList(0, limite) : candidatos;

        var ids = pagina.stream().map(Processo::getContratoId).filter(Objects::nonNull).distinct().toList();
        Map<UUID, Contrato> contratoPorId = new HashMap<>();
        if (!ids.isEmpty()) contratos.findAllById(ids).forEach(c -> contratoPorId.put(c.getId(), c));

        Instant agora = clock.instant();
        List<DespachoDto.Item> itens = new ArrayList<>();
        for (Processo p : pagina) {
            Contrato c = p.getContratoId() == null ? null : contratoPorId.get(p.getContratoId());
            AvaliacaoDeRisco risco = escudo.avaliar(p, c);
            var acoes = processoService.acoesDisponiveis(p, risco, papeis).stream()
                    .filter(a -> ACOES_DE_DESPACHO.contains(a.acao())).toList();
            itens.add(new DespachoDto.Item(p.getId(), p.getNumero(), p.getTipo(), p.getAssunto(),
                    p.getPrioridade().name(), p.getStatusAtual(), p.getMesaAtual(), p.getEntrouNaMesaEm(),
                    p.getPrazoFinal(), p.getPrazoFinal() != null && agora.isAfter(p.getPrazoFinal()),
                    p.getValorEnvolvido(),
                    c == null ? null : new DespachoDto.ContratoResumo(c.getId(), c.getNumero() + "/" + c.getAno(),
                            c.getObjeto(), c.getFornecedorRazaoSocial(), c.getSecretariaNome()),
                    risco, acoes));
        }
        return new DespachoDto.Fila(total, itens);
    }

    private static Set<String> papeisDoUsuario() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth instanceof JwtAuthenticationToken jwt ? UsuarioAutenticado.from(jwt.getToken()).papeis() : Set.of();
    }
}
