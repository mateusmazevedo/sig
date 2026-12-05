package br.com.aetos.sig.auth;

import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import br.com.aetos.sig.shared.error.RegraNegocioException;
import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Regras da edicao de perfis, sem Spring e sem Docker. O isolamento por tenant (404) e do RLS: ver a integracao. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class UsuarioServiceAlterarPerfisTest {

    @Mock UsuarioRepository usuarios;
    @Mock PerfilRepository perfis;
    @Mock PasswordEncoder encoder;
    @Mock EntityManager em;
    @InjectMocks UsuarioService service;

    private final Map<Papel, Perfil> catalogo = new EnumMap<>(Papel.class);
    private final UUID adminId = UUID.randomUUID();
    private final UUID alvoId = UUID.randomUUID();

    @BeforeEach
    void preparar() {
        for (Papel p : Papel.values()) {
            Perfil perfil = new Perfil();
            perfil.setId(UUID.randomUUID());
            perfil.setCodigo(p);
            perfil.setNome(p.name());
            catalogo.put(p, perfil);
        }
        when(perfis.findByCodigo(any())).thenAnswer(inv -> Optional.ofNullable(catalogo.get((Papel) inv.getArgument(0))));
        when(usuarios.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private Usuario usuario(UUID id, String cnpj, Papel... papeis) {
        Usuario u = new Usuario();
        u.setId(id);
        u.setNome("Fulano");
        u.setEmail("fulano@rosario.gov.br");
        u.setFornecedorCnpj(cnpj);
        for (Papel p : papeis) u.atribuir(catalogo.get(p));
        when(usuarios.buscarComPerfisPorId(id)).thenReturn(Optional.of(u));
        return u;
    }

    private UsuarioAutenticado admin(String... papeis) {
        return new UsuarioAutenticado(adminId, "admin@rosario.gov.br", Set.of(papeis), null);
    }

    private static UsuarioDto.AlterarPerfis perfis(String cnpj, Papel... papeis) {
        return new UsuarioDto.AlterarPerfis(Set.of(papeis), cnpj);
    }

    // ---------------------------------------------------------------- substituicao

    @Test
    void substituiOsPerfisAplicandoADiferenca() {
        Usuario alvo = usuario(alvoId, null, Papel.FISCAL, Papel.SECRETARIO);
        UsuarioPerfil quePermanece = alvo.getPerfis().stream()
                .filter(v -> v.getPerfil().getCodigo() == Papel.FISCAL).findFirst().orElseThrow();

        UsuarioDto.Item item = service.alterarPerfis(alvoId, perfis(null, Papel.FISCAL, Papel.PREFEITO), admin("ADMIN_LOCAL"));

        assertThat(item.perfis()).containsExactlyInAnyOrder(Papel.FISCAL, Papel.PREFEITO);   // SECRETARIO saiu
        assertThat(alvo.getPerfis()).contains(quePermanece);                                 // o vinculo mantido e o mesmo objeto
        verify(em).lock(alvo, LockModeType.OPTIMISTIC_FORCE_INCREMENT);
        verify(usuarios).saveAndFlush(alvo);
    }

    @Test
    void listaIgualNaoGravaNada() {
        usuario(alvoId, null, Papel.FISCAL, Papel.SECRETARIO);

        service.alterarPerfis(alvoId, perfis(null, Papel.SECRETARIO, Papel.FISCAL), admin("ADMIN_LOCAL"));

        verify(usuarios, never()).saveAndFlush(any());
        verify(em, never()).lock(any(), any());
    }

    @Test
    void usuarioInexistenteOuDeOutroMunicipioE404() {
        when(usuarios.buscarComPerfisPorId(alvoId)).thenReturn(Optional.empty());   // o RLS esconde a linha alheia

        assertThatThrownBy(() -> service.alterarPerfis(alvoId, perfis(null, Papel.FISCAL), admin("ADMIN_LOCAL")))
                .isInstanceOf(RecursoNaoEncontradoException.class);
        verify(usuarios, never()).saveAndFlush(any());
    }

    @Test
    void perfilQueOMunicipioNaoTemE422() {
        usuario(alvoId, null, Papel.FISCAL);
        catalogo.remove(Papel.CONTROLE_INTERNO);

        assertThatThrownBy(() -> service.alterarPerfis(alvoId, perfis(null, Papel.CONTROLE_INTERNO), admin("ADMIN_LOCAL")))
                .isInstanceOf(RegraNegocioException.class)
                .extracting(e -> ((RegraNegocioException) e).getCodigo()).isEqualTo("PERFIL_INDISPONIVEL");
        verify(usuarios, never()).saveAndFlush(any());
    }

    // ---------------------------------------------------------------- MASTER

    @Test
    void adminLocalNaoConcedeMaster() {
        usuario(alvoId, null, Papel.FISCAL);

        assertThatThrownBy(() -> service.alterarPerfis(alvoId, perfis(null, Papel.FISCAL, Papel.MASTER), admin("ADMIN_LOCAL")))
                .isInstanceOf(AccessDeniedException.class);
        verify(usuarios, never()).saveAndFlush(any());
    }

    @Test
    void masterConcedeMaster() {
        Usuario alvo = usuario(alvoId, null, Papel.FISCAL);

        service.alterarPerfis(alvoId, perfis(null, Papel.FISCAL, Papel.MASTER), admin("MASTER"));

        assertThat(alvo.papeis()).contains(Papel.MASTER);
    }

    @Test
    void adminLocalNaoAlteraContaMaster() {
        usuario(alvoId, null, Papel.MASTER, Papel.PREFEITO);

        assertThatThrownBy(() -> service.alterarPerfis(alvoId, perfis(null, Papel.PREFEITO), admin("ADMIN_LOCAL")))
                .isInstanceOf(AccessDeniedException.class);   // nem para REBAIXAR um master
        verify(usuarios, never()).saveAndFlush(any());
    }

    @Test
    void masterAlteraContaMaster() {
        Usuario alvo = usuario(alvoId, null, Papel.MASTER, Papel.PREFEITO);

        service.alterarPerfis(alvoId, perfis(null, Papel.PREFEITO), admin("MASTER"));

        assertThat(alvo.papeis()).containsExactly(Papel.PREFEITO);
    }

    // ---------------------------------------------------------------- auto-edicao

    @Test
    void adminNaoTiraDeSiOProprioAcessoAdministrativo() {
        usuario(adminId, null, Papel.ADMIN_LOCAL, Papel.PREFEITO);

        assertThatThrownBy(() -> service.alterarPerfis(adminId, perfis(null, Papel.PREFEITO), admin("ADMIN_LOCAL")))
                .isInstanceOf(RegraNegocioException.class)
                .extracting(e -> ((RegraNegocioException) e).getCodigo())
                .isEqualTo("NAO_PODE_REMOVER_O_PROPRIO_ACESSO_ADMINISTRATIVO");
    }

    @Test
    void adminPodeMudarSeusOutrosPerfisMantendoOAdministrativo() {
        Usuario eu = usuario(adminId, null, Papel.ADMIN_LOCAL, Papel.PREFEITO);

        service.alterarPerfis(adminId, perfis(null, Papel.ADMIN_LOCAL, Papel.FISCAL), admin("ADMIN_LOCAL"));

        assertThat(eu.papeis()).containsExactlyInAnyOrder(Papel.ADMIN_LOCAL, Papel.FISCAL);
    }

    // ---------------------------------------------------------------- terceirizada e CNPJ

    @Test
    void terceirizadaExigeCnpjELimpaOutrosPerfis() {
        usuario(alvoId, null, Papel.FISCAL);

        assertThatThrownBy(() -> service.alterarPerfis(alvoId, perfis(null, Papel.TERCEIRIZADA), admin("ADMIN_LOCAL")))
                .extracting(e -> ((RegraNegocioException) e).getCodigo()).isEqualTo("CNPJ_OBRIGATORIO");
        assertThatThrownBy(() -> service.alterarPerfis(alvoId, perfis("11222333000181", Papel.TERCEIRIZADA, Papel.FISCAL), admin("ADMIN_LOCAL")))
                .extracting(e -> ((RegraNegocioException) e).getCodigo()).isEqualTo("TERCEIRIZADA_EXCLUSIVO");
    }

    @Test
    void viraTerceirizadaComCnpj_eAoSairDoPerfilOCnpjSomeSozinho() {
        Usuario alvo = usuario(alvoId, null, Papel.FISCAL);

        service.alterarPerfis(alvoId, perfis("11222333000181", Papel.TERCEIRIZADA), admin("ADMIN_LOCAL"));
        assertThat(alvo.papeis()).containsExactly(Papel.TERCEIRIZADA);
        assertThat(alvo.getFornecedorCnpj()).isEqualTo("11222333000181");

        service.alterarPerfis(alvoId, perfis(null, Papel.FISCAL), admin("ADMIN_LOCAL"));
        assertThat(alvo.papeis()).containsExactly(Papel.FISCAL);
        assertThat(alvo.getFornecedorCnpj()).isNull();
    }

    @Test
    void terceirizadaQueJaTemCnpjNaoPrecisaReenviar_masPodeTrocar() {
        Usuario alvo = usuario(alvoId, "11222333000181", Papel.TERCEIRIZADA);

        // mesma lista, sem CNPJ: nada muda
        service.alterarPerfis(alvoId, perfis(null, Papel.TERCEIRIZADA), admin("ADMIN_LOCAL"));
        verify(usuarios, never()).saveAndFlush(any());

        // mesma lista, CNPJ novo: grava
        service.alterarPerfis(alvoId, perfis("99888777000166", Papel.TERCEIRIZADA), admin("ADMIN_LOCAL"));
        assertThat(alvo.getFornecedorCnpj()).isEqualTo("99888777000166");
    }

    @Test
    void cnpjForaDeTerceirizadaE422() {
        usuario(alvoId, null, Papel.FISCAL);

        assertThatThrownBy(() -> service.alterarPerfis(alvoId, perfis("11222333000181", Papel.FISCAL), admin("ADMIN_LOCAL")))
                .extracting(e -> ((RegraNegocioException) e).getCodigo()).isEqualTo("CNPJ_SOMENTE_TERCEIRIZADA");
    }
}
