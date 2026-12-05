package br.com.aetos.sig.auth;

import br.com.aetos.sig.shared.error.ConflitoException;
import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import br.com.aetos.sig.shared.error.RegraNegocioException;
import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import br.com.aetos.sig.shared.web.PaginaResponse;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Gestao de acessos do PROPRIO municipio. O isolamento e do RLS/@TenantId: nenhuma consulta daqui alcanca
 * outro tenant, e um id de outro municipio se comporta como inexistente (404). Aqui ficam as regras:
 *  - quem pode conceder o que (MASTER so por MASTER) e quem pode mexer em quem;
 *  - terceirizada e um perfil exclusivo e exige CNPJ;
 *  - ninguem inativa a si mesmo; senha provisoria nunca e escolhida por quem administra.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UsuarioService {

    private static final int TAMANHO_MAXIMO = 100;

    private final UsuarioRepository usuarios;
    private final PerfilRepository perfis;
    private final PasswordEncoder encoder;
    private final EntityManager em;
    private final br.com.aetos.sig.secretaria.SecretariaRepository secretarias;

    // ------------------------------------------------------------------ consulta

    public PaginaResponse<UsuarioDto.Item> listar(String busca, Boolean ativo, int pagina, int tamanho) {
        Specification<Usuario> filtro = (root, query, cb) -> cb.conjunction();
        if (ativo != null) {
            filtro = filtro.and((root, query, cb) -> cb.equal(root.get("ativo"), ativo));
        }
        if (busca != null && !busca.isBlank()) {
            String termo = "%" + escapar(busca.trim().toLowerCase(Locale.ROOT)) + "%";
            filtro = filtro.and((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("nome")), termo, '\\'),
                    cb.like(cb.lower(root.get("email")), termo, '\\')));
        }
        // ordenacao fixa: o cliente nao escolhe (evita ordenar por campo sensivel, como o hash)
        PageRequest pageable = PageRequest.of(Math.max(0, pagina), Math.min(TAMANHO_MAXIMO, Math.max(1, tamanho)),
                Sort.by(Sort.Order.asc("nome").ignoreCase(), Sort.Order.asc("id")));
        return PaginaResponse.de(usuarios.findAll(filtro, pageable), UsuarioDto.Item::de);
    }

    /** Perfis que quem esta logado pode conceder (MASTER so aparece para quem e MASTER). */
    public List<UsuarioDto.PerfilOpcao> perfisAtribuiveis(UsuarioAutenticado ator) {
        return perfis.findAll().stream()
                .filter(p -> p.getCodigo() != Papel.MASTER || ator.temPapel(UsuarioAutenticado.MASTER))
                .sorted(Comparator.comparing(Perfil::getCodigo))
                .map(p -> new UsuarioDto.PerfilOpcao(p.getCodigo(), p.getNome()))
                .toList();
    }

    // ------------------------------------------------------------------ comandos

    @Transactional
    public UsuarioDto.Criado criar(UsuarioDto.Criar r, UsuarioAutenticado ator) {
        Set<Papel> pedidos = r.perfis();
        if (pedidos.contains(Papel.MASTER) && !ator.temPapel(UsuarioAutenticado.MASTER)) {
            throw new AccessDeniedException("Somente um administrador master pode conceder o perfil MASTER");
        }
        String cnpj = resolverCnpj(pedidos, r.fornecedorCnpj(), null);

        String email = r.email().trim().toLowerCase(Locale.ROOT);
        if (usuarios.existsByEmail(email)) {
            throw new ConflitoException("Já existe um usuário com o e-mail " + email);
        }

        UUID secretaria = resolverSecretaria(r.secretariaId());
        exigirSecretariaSeRestrito(pedidos, secretaria);

        String senhaTemporaria = GeradorSenha.gerar();
        Usuario u = new Usuario();
        u.setNome(r.nome().trim());
        u.setEmail(email);
        u.setFornecedorCnpj(cnpj);
        u.setTelefoneWhatsapp(normalizarTelefone(r.telefoneWhatsapp()));
        u.setSecretariaId(secretaria);
        u.definirSenha(encoder.encode(senhaTemporaria), true);
        pedidos.forEach(papel -> u.atribuir(perfilDoMunicipio(papel)));
        return new UsuarioDto.Criado(UsuarioDto.Item.de(usuarios.saveAndFlush(u)), senhaTemporaria);
    }

    /**
     * Substitui os perfis do usuario. Em vez de apagar tudo e recriar, aplica a DIFERENCA (remove o que saiu,
     * acrescenta o que entrou): os vinculos que continuam mantem a data e o autor originais.
     *
     * Regras: conta de outro municipio e 404 (RLS); so MASTER concede MASTER e so MASTER altera conta MASTER;
     * terceirizada e exclusiva e exige CNPJ; e quem administra nao pode tirar de SI MESMO o acesso
     * administrativo (evita ficar sem ninguem capaz de reverter). OPTIMISTIC_FORCE_INCREMENT faz duas
     * edicoes simultaneas da mesma conta resultarem em 409 em vez de uma sobrescrever a outra em silencio.
     */
    @Transactional
    public UsuarioDto.Item alterarPerfis(UUID id, UsuarioDto.AlterarPerfis r, UsuarioAutenticado ator) {
        Usuario alvo = carregar(id);
        exigirPodeGerir(alvo, ator);

        Set<Papel> novos = r.perfis();
        if (novos.contains(Papel.MASTER) && !ator.temPapel(UsuarioAutenticado.MASTER)) {
            throw new AccessDeniedException("Somente um administrador master pode conceder o perfil MASTER");
        }
        if (id.equals(ator.id())) {
            exigirManterAcessoAdministrativo(alvo, novos);
        }
        String cnpj = resolverCnpj(novos, r.fornecedorCnpj(), alvo.getFornecedorCnpj());
        UUID secretaria = r.secretariaId() != null ? resolverSecretaria(r.secretariaId()) : alvo.getSecretariaId();

        Set<Papel> atuais = new HashSet<>(alvo.papeis());
        if (atuais.equals(novos) && Objects.equals(cnpj, alvo.getFornecedorCnpj())
                && Objects.equals(secretaria, alvo.getSecretariaId())) {
            return UsuarioDto.Item.de(alvo); // nada a fazer
        }

        // resolve TODOS os perfis novos antes de mexer na colecao
        List<Perfil> aAdicionar = novos.stream().filter(p -> !atuais.contains(p)).map(this::perfilDoMunicipio).toList();
        alvo.getPerfis().removeIf(vinculo -> !novos.contains(vinculo.getPerfil().getCodigo()));
        aAdicionar.forEach(alvo::atribuir);
        alvo.setFornecedorCnpj(cnpj);
        exigirSecretariaSeRestrito(novos, secretaria);
        alvo.setSecretariaId(secretaria);

        em.lock(alvo, LockModeType.OPTIMISTIC_FORCE_INCREMENT);
        usuarios.saveAndFlush(alvo);

        // trilha das mudancas de acesso: os vinculos removidos nao deixam rastro na tabela
        log.info("Perfis alterados: usuario={} por={} antes={} depois={}", alvo.getId(), ator.username(),
                atuais.stream().sorted().toList(), novos.stream().sorted().toList());
        return UsuarioDto.Item.de(alvo);
    }

    /** Troca a secretaria do usuario (nulo remove). Secretaria de outro municipio nao existe para esta consulta (404). */
    @Transactional
    public UsuarioDto.Item alterarSecretaria(UUID id, UUID secretariaId, UsuarioAutenticado ator) {
        Usuario alvo = carregar(id);
        exigirPodeGerir(alvo, ator);
        UUID secretaria = resolverSecretaria(secretariaId);
        exigirSecretariaSeRestrito(new HashSet<>(alvo.papeis()), secretaria);
        alvo.setSecretariaId(secretaria);
        em.lock(alvo, LockModeType.OPTIMISTIC_FORCE_INCREMENT);   // o JWT ja emitido continua valendo ate expirar
        log.info("Secretaria alterada: usuario={} por={} secretaria={}", alvo.getId(), ator.username(), alvo.getSecretariaId());
        return UsuarioDto.Item.de(usuarios.saveAndFlush(alvo));
    }

    /** SECRETARIO e GESTOR_CONTRATO atuam so na propria secretaria: sem ela, o acesso nao enxergaria nada. */
    private static void exigirSecretariaSeRestrito(Set<Papel> perfis, UUID secretariaId) {
        if (secretariaId == null && (perfis.contains(Papel.SECRETARIO) || perfis.contains(Papel.GESTOR_CONTRATO))) {
            throw RegraNegocioException.of("SECRETARIA_OBRIGATORIA",
                    "Informe a secretaria: secretário e gestor de contrato atuam só na própria secretaria");
        }
    }

    private UUID resolverSecretaria(UUID secretariaId) {
        if (secretariaId == null) {
            return null;
        }
        return secretarias.findById(secretariaId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Secretaria", secretariaId)).getId();
    }

    /** Troca o celular do WhatsApp (nulo remove). Mesma regra de quem pode gerir a conta. */
    @Transactional
    public UsuarioDto.Item alterarContato(UUID id, String telefoneWhatsapp, UsuarioAutenticado ator) {
        Usuario alvo = carregar(id);
        exigirPodeGerir(alvo, ator);
        alvo.setTelefoneWhatsapp(normalizarTelefone(telefoneWhatsapp));
        return UsuarioDto.Item.de(usuarios.saveAndFlush(alvo));
    }

    @Transactional
    public UsuarioDto.Item alterarStatus(UUID id, boolean ativo, UsuarioAutenticado ator) {
        Usuario alvo = carregar(id);
        exigirPodeGerir(alvo, ator);
        if (!ativo && id.equals(ator.id())) {
            throw RegraNegocioException.of("NAO_PODE_INATIVAR_A_SI_MESMO",
                    "Você não pode inativar a sua própria conta");
        }
        alvo.setAtivo(ativo);
        if (ativo) alvo.desbloquear(); // reativar tambem libera um bloqueio por tentativas
        return UsuarioDto.Item.de(usuarios.saveAndFlush(alvo));
    }

    /** Gera uma senha provisoria nova (valida so ate a troca) e libera a conta. Mostrada uma unica vez. */
    @Transactional
    public UsuarioDto.SenhaTemporaria redefinirSenha(UUID id, UsuarioAutenticado ator) {
        Usuario alvo = carregar(id);
        exigirPodeGerir(alvo, ator);
        if (id.equals(ator.id())) {
            throw RegraNegocioException.of("USE_A_TROCA_DE_SENHA",
                    "Para mudar a sua própria senha use a troca de senha, não a redefinição");
        }
        String senhaTemporaria = GeradorSenha.gerar();
        alvo.definirSenha(encoder.encode(senhaTemporaria), true);
        usuarios.saveAndFlush(alvo);
        return new UsuarioDto.SenhaTemporaria(senhaTemporaria);
    }

    /** O proprio usuario troca a senha (exige a atual). Encerra a obrigacao de troca. */
    @Transactional
    public void alterarPropriaSenha(UsuarioAutenticado ator, UsuarioDto.AlterarSenha r) {
        if (ator.id() == null) throw AutenticacaoException.sessaoInvalida();
        Usuario u = usuarios.buscarComPerfisPorId(ator.id())
                .filter(Usuario::isAtivo)
                .orElseThrow(AutenticacaoException::sessaoInvalida);
        // 422 (e nao 401): um 401 aqui derrubaria a sessao no front, e a pessoa so errou a senha atual
        if (!encoder.matches(r.senhaAtual(), u.getSenhaHash())) {
            throw RegraNegocioException.of("SENHA_ATUAL_INCORRETA", "A senha atual está incorreta");
        }
        PoliticaSenha.violacao(r.novaSenha(), u.getEmail()).ifPresent(motivo -> {
            throw RegraNegocioException.of("SENHA_FRACA", motivo);
        });
        if (encoder.matches(r.novaSenha(), u.getSenhaHash())) {
            throw RegraNegocioException.of("SENHA_REPETIDA", "A nova senha deve ser diferente da atual");
        }
        u.definirSenha(encoder.encode(r.novaSenha()), false);
        usuarios.saveAndFlush(u);
    }

    // ------------------------------------------------------------------ regras

    private Usuario carregar(UUID id) {
        return usuarios.buscarComPerfisPorId(id).orElseThrow(() -> new RecursoNaoEncontradoException("Usuário", id));
    }

    /** Conta MASTER so e gerida por MASTER: um ADMIN_LOCAL nao pode se promover mexendo na conta de quem esta acima. */
    private void exigirPodeGerir(Usuario alvo, UsuarioAutenticado ator) {
        if (alvo.possuiPapel(Papel.MASTER) && !ator.temPapel(UsuarioAutenticado.MASTER)) {
            throw new AccessDeniedException("Somente um administrador master pode gerenciar esta conta");
        }
    }

    /**
     * Define o CNPJ que a conta deve ter com os perfis pedidos.
     * Terceirizada: exclusiva, exige CNPJ (o informado ou, se ja era terceirizada, o que ja tinha).
     * Demais perfis: nao admitem CNPJ, e o campo fica vazio.
     */
    private static String resolverCnpj(Set<Papel> pedidos, String informado, String atual) {
        boolean informou = informado != null && !informado.isBlank();
        if (pedidos.contains(Papel.TERCEIRIZADA)) {
            if (pedidos.size() > 1) {
                throw RegraNegocioException.of("TERCEIRIZADA_EXCLUSIVO",
                        "Usuário de empresa terceirizada não pode ter outros perfis");
            }
            String cnpj = informou ? informado : atual;
            if (cnpj == null || cnpj.isBlank()) {
                throw RegraNegocioException.of("CNPJ_OBRIGATORIO",
                        "Informe o CNPJ da empresa para o perfil de terceirizada");
            }
            return cnpj;
        }
        if (informou) {
            throw RegraNegocioException.of("CNPJ_SOMENTE_TERCEIRIZADA",
                    "O CNPJ só se aplica ao perfil de empresa terceirizada");
        }
        return null;
    }

    private static void exigirManterAcessoAdministrativo(Usuario alvo, Set<Papel> novos) {
        for (Papel privilegio : List.of(Papel.ADMIN_LOCAL, Papel.MASTER)) {
            if (alvo.possuiPapel(privilegio) && !novos.contains(privilegio)) {
                throw RegraNegocioException.of("NAO_PODE_REMOVER_O_PROPRIO_ACESSO_ADMINISTRATIVO",
                        "Você não pode remover o seu próprio perfil " + privilegio
                                + ". Peça a outro administrador.");
            }
        }
    }

    private Perfil perfilDoMunicipio(Papel papel) {
        return perfis.findByCodigo(papel).orElseThrow(() -> RegraNegocioException.of(
                "PERFIL_INDISPONIVEL", "O perfil " + papel + " não está disponível neste município"));
    }

    /** So digitos; vazio ou nulo vira null (sem celular). A validacao de formato ja foi feita no DTO. */
    static String normalizarTelefone(String informado) {
        if (informado == null) return null;
        String digitos = informado.replaceAll("\\D", "");
        return digitos.isEmpty() ? null : digitos;
    }

    /** Escapa os curingas do LIKE: "100%" busca o texto literal, nao "tudo que comeca com 100". */
    private static String escapar(String termo) {
        return termo.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
