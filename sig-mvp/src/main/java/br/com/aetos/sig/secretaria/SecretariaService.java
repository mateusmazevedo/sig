package br.com.aetos.sig.secretaria;

import br.com.aetos.sig.shared.error.ConflitoException;
import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Cadastro de secretarias do municipio (o tenant vem do contexto: Hibernate + RLS). */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SecretariaService {

    private final SecretariaRepository secretarias;
    private final EscopoSecretaria escopo;

    /** Usuario de secretaria ve so a propria; os demais, todas. */
    public List<SecretariaDto.Item> listar() {
        Escopo e = escopo.atual();
        if (e.semAcesso()) {
            return List.of();
        }
        return secretarias.findAllByOrderByNomeAsc().stream()
                .filter(s -> e.permite(s.getId()))
                .map(SecretariaDto.Item::de).toList();
    }

    public Secretaria buscar(UUID id) {
        return secretarias.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Secretaria", id));
    }

    @Transactional
    public SecretariaDto.Item criar(SecretariaDto.Criar r) {
        String codigo = r.codigo().trim();
        String nome = r.nome().trim();
        if (secretarias.existsByCodigoIgnoreCase(codigo)) {
            throw new ConflitoException("Já existe uma secretaria com o código " + codigo);
        }
        if (secretarias.existsByNomeIgnoreCase(nome)) {
            throw new ConflitoException("Já existe uma secretaria com o nome " + nome);
        }
        Secretaria s = new Secretaria();
        s.setCodigo(codigo);
        s.setNome(nome);
        return SecretariaDto.Item.de(secretarias.saveAndFlush(s));
    }
}
