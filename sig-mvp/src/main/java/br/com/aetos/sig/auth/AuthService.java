package br.com.aetos.sig.auth;

import br.com.aetos.sig.shared.tenant.TenantCatalogoRepository;
import br.com.aetos.sig.shared.tenant.TenantContext;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Login por e-mail e senha.
 *
 *  1. O municipio sai do subdominio (catalogo de tenants, sem RLS).
 *  2. Define o tenant no contexto e abre transacao: a partir dai o RLS ja so mostra usuarios daquele municipio.
 *  3. Confere a senha (BCrypt) e registra tentativa falha / sucesso numa transacao que SEMPRE commita
 *     (o contador de falhas precisa persistir mesmo quando o login e recusado).
 *  4. Fora da transacao, assina o JWT.
 *
 * Todo caminho de recusa gasta o mesmo tempo de um BCrypt, e responde a mesma mensagem: nao da para
 * descobrir por tempo nem por texto se o municipio, o e-mail ou a senha estava errado.
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final int MAX_BYTES_SENHA = 72; // limite do BCrypt

    private record Tentativa(UsuarioToken usuario, Instant bloqueadoAte) {
        static Tentativa ok(UsuarioToken u) { return new Tentativa(u, null); }
        static Tentativa falha() { return new Tentativa(null, null); }
        static Tentativa bloqueado(Instant ate) { return new Tentativa(null, ate); }
    }

    private final TenantCatalogoRepository tenants;
    private final UsuarioRepository usuarios;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    private String hashFalso;

    @PostConstruct
    void prepararHashFalso() {
        hashFalso = encoder.encode("senha-que-nao-existe");
    }

    public AuthDto.LoginResposta login(String dominio, String email, String senha) {
        Optional<TenantCatalogoRepository.TenantResumo> tenant =
                dominio == null ? Optional.empty() : tenants.porSubdominio(dominio);
        if (tenant.isEmpty() || senha.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES_SENHA) {
            gastarTempo(senha);
            throw AutenticacaoException.credenciaisInvalidas();
        }

        Tentativa tentativa;
        try {
            tentativa = comoTenant(tenant.get().id(), () -> tentar(email, senha));
        } catch (ObjectOptimisticLockingFailureException corrida) {
            throw AutenticacaoException.credenciaisInvalidas(); // dois logins simultaneos na mesma conta
        }

        if (tentativa.bloqueadoAte() != null) {
            long segundos = Math.max(1, Duration.between(clock.instant(), tentativa.bloqueadoAte()).toSeconds());
            throw new ContaBloqueadaException(segundos);
        }
        if (tentativa.usuario() == null) {
            throw AutenticacaoException.credenciaisInvalidas();
        }
        JwtService.TokenEmitido token = jwt.emitir(tentativa.usuario());
        return new AuthDto.LoginResposta(token.valor(), "Bearer", token.expiraEm(),
                AuthDto.UsuarioResumo.de(tentativa.usuario()));
    }

    /** Dados atuais de quem esta logado. Usuario desativado depois do login perde o acesso aqui. */
    @Transactional(readOnly = true)
    public AuthDto.UsuarioResumo me(UUID usuarioId) {
        Usuario u = usuarios.buscarComPerfisPorId(usuarioId)
                .filter(Usuario::isAtivo)
                .orElseThrow(AutenticacaoException::sessaoInvalida);
        return AuthDto.UsuarioResumo.de(UsuarioToken.de(u));
    }

    private Tentativa tentar(String email, String senha) {
        Instant agora = clock.instant();
        Optional<Usuario> achado = usuarios.buscarComPerfisPorEmail(email.trim().toLowerCase(Locale.ROOT));
        if (achado.isEmpty()) {
            gastarTempo(senha);
            return Tentativa.falha();
        }
        Usuario u = achado.get();
        if (u.bloqueadoEm(agora)) {
            return Tentativa.bloqueado(u.getBloqueadoAte());
        }
        boolean confere = encoder.matches(senha, u.getSenhaHash());
        if (!confere) {
            if (u.isAtivo()) u.registrarFalha(agora);
            return Tentativa.falha();
        }
        if (!u.isAtivo()) {
            return Tentativa.falha();
        }
        u.registrarSucesso(agora);
        return Tentativa.ok(UsuarioToken.de(u));
    }

    private <T> T comoTenant(UUID tenantId, Supplier<T> acao) {
        Optional<UUID> anterior = TenantContext.current();
        TenantContext.set(tenantId);
        try {
            return new TransactionTemplate(transactionManager).execute(status -> acao.get());
        } finally {
            anterior.ifPresentOrElse(TenantContext::set, TenantContext::clear);
        }
    }

    /** Iguala o tempo das recusas ao de uma conferencia real de senha. */
    private void gastarTempo(String senha) {
        encoder.matches(senha.length() > MAX_BYTES_SENHA ? senha.substring(0, MAX_BYTES_SENHA) : senha, hashFalso);
    }
}
