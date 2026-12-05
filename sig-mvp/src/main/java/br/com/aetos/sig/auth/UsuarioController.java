package br.com.aetos.sig.auth;

import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import br.com.aetos.sig.shared.web.PaginaResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Gestao de acessos. Somente ADMIN_LOCAL e PREFEITO (e MASTER, a operacao da plataforma), e sempre dentro do proprio municipio (tenant do token).
 * Os erros saem em RFC 7807 pelo ApiExceptionHandler: 400 validacao, 403 sem permissao, 404 (inclui conta de
 * outro municipio), 409 e-mail duplicado e 422 regra de negocio.
 */
@RestController
@RequestMapping("/api/v1/usuarios")
@RequiredArgsConstructor
public class UsuarioController {

    private static final String ADMIN = "hasAnyRole('ADMIN_LOCAL','PREFEITO','MASTER')";

    private final UsuarioService service;

    @GetMapping
    @PreAuthorize(ADMIN)
    public PaginaResponse<UsuarioDto.Item> listar(
            @RequestParam(required = false) String busca,
            @RequestParam(required = false) Boolean ativo,
            @RequestParam(defaultValue = "0") int pagina,
            @RequestParam(defaultValue = "10") int tamanho) {
        return service.listar(busca, ativo, pagina, tamanho);
    }

    /** Perfis que o usuario logado pode conceder (alimenta os chips do formulario). */
    @GetMapping("/perfis")
    @PreAuthorize(ADMIN)
    public List<UsuarioDto.PerfilOpcao> perfis(@AuthenticationPrincipal Jwt jwt) {
        return service.perfisAtribuiveis(UsuarioAutenticado.from(jwt));
    }

    /** Cria o usuario com uma senha provisoria, devolvida UMA vez no corpo (o servidor so guarda o hash). */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(ADMIN)
    public ResponseEntity<UsuarioDto.Criado> criar(@Valid @RequestBody UsuarioDto.Criar request,
                                                   @AuthenticationPrincipal Jwt jwt) {
        return semCache(HttpStatus.CREATED, service.criar(request, UsuarioAutenticado.from(jwt)));
    }

    @PutMapping("/{id}/status")
    @PreAuthorize(ADMIN)
    public UsuarioDto.Item alterarStatus(@PathVariable UUID id, @Valid @RequestBody UsuarioDto.AlterarStatus request,
                                         @AuthenticationPrincipal Jwt jwt) {
        return service.alterarStatus(id, request.ativo(), UsuarioAutenticado.from(jwt));
    }

    /**
     * Substitui os perfis do usuario pela lista enviada (nao e incremental).
     *
     * LIMITACAO CONHECIDA (JWT stateless): os papeis ficam GRAVADOS DENTRO do token (claim "roles") e o
     * Spring Security autoriza por ele, sem consultar o banco. Logo, a mudanca de perfil NAO vale para quem
     * ja esta logado: o token que o usuario editado tem no navegador continua com os papeis ANTIGOS ate
     * expirar (sig.jwt.expira-em, hoje 4 h) ou ate ele entrar de novo. Na pratica:
     *   - CONCESSAO: o novo acesso so aparece no proximo login;
     *   - REVOGACAO: quem perdeu um perfil (inclusive ADMIN_LOCAL) continua com ele ate o token vencer.
     * O que ja mitiga: o login seguinte emite o token com os papeis novos; e inativar a conta barra o
     * login e faz /usuarios/me responder 401 (mas as demais rotas aceitam o token antigo ate vencer).
     * DECISAO DO MVP: manter a infraestrutura enxuta (so PostgreSQL), sem Redis. O contorno adotado foi
     * reduzir sig.jwt.expira-em de 8 h para 4 h. Se uma revogacao precisar valer na hora, reduza-o ainda mais.
     *
     * TODO(seguranca): implementar JWT blacklist com Redis para revogacao imediata. Esboco:
     *   1. ao alterar perfis ou inativar, gravar no Redis a chave "revogado:{usuarioId}" = instante da
     *      mudanca, com TTL = validade maxima do token (expira-em);
     *   2. um OAuth2TokenValidator no JwtDecoder (auth/JwtConfig) recusa o token cujo "iat" seja anterior a
     *      esse instante, e o front trata o 401 como sessao encerrada (ja redireciona ao login);
     *   3. o TTL faz a chave sumir sozinha quando todos os tokens antigos ja tiverem expirado, sem lixo.
     */
    /** Celular do WhatsApp da conta (usado pelo gatilho do Anti-Gaveta). Nulo remove. */
    @PutMapping("/{id}/contato")
    @PreAuthorize(ADMIN)
    public UsuarioDto.Item alterarContato(@PathVariable UUID id, @Valid @RequestBody UsuarioDto.AlterarContato request,
                                          @AuthenticationPrincipal Jwt jwt) {
        return service.alterarContato(id, request.telefoneWhatsapp(), UsuarioAutenticado.from(jwt));
    }

    /** Secretaria do usuario: define o escopo de SECRETARIO e GESTOR_CONTRATO. O novo escopo vale no proximo login. */
    @PutMapping("/{id}/secretaria")
    @PreAuthorize(ADMIN)
    public UsuarioDto.Item alterarSecretaria(@PathVariable UUID id, @Valid @RequestBody UsuarioDto.AlterarSecretaria request,
                                             @AuthenticationPrincipal Jwt jwt) {
        return service.alterarSecretaria(id, request.secretariaId(), UsuarioAutenticado.from(jwt));
    }

    @PutMapping("/{id}/perfis")
    @PreAuthorize(ADMIN)
    public UsuarioDto.Item alterarPerfis(@PathVariable UUID id, @Valid @RequestBody UsuarioDto.AlterarPerfis request,
                                         @AuthenticationPrincipal Jwt jwt) {
        return service.alterarPerfis(id, request, UsuarioAutenticado.from(jwt));
    }

    /** Redefine a senha de outra conta: gera uma provisoria nova (mostrada UMA vez) e libera um eventual bloqueio. */
    @PostMapping("/{id}/redefinir-senha")
    @PreAuthorize(ADMIN)
    public ResponseEntity<UsuarioDto.SenhaTemporaria> redefinirSenha(@PathVariable UUID id,
                                                                     @AuthenticationPrincipal Jwt jwt) {
        return semCache(HttpStatus.OK, service.redefinirSenha(id, UsuarioAutenticado.from(jwt)));
    }

    /** Qualquer usuario autenticado troca a PROPRIA senha (exige a atual). */
    @PutMapping("/me/senha")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void alterarPropriaSenha(@Valid @RequestBody UsuarioDto.AlterarSenha request,
                                    @AuthenticationPrincipal Jwt jwt) {
        service.alterarPropriaSenha(UsuarioAutenticado.from(jwt), request);
    }

    /** Respostas com senha provisoria jamais ficam em cache de navegador ou proxy. */
    private static <T> ResponseEntity<T> semCache(HttpStatus status, T corpo) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(corpo);
    }
}
