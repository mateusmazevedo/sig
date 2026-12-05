import type { SecretariaItem, UsuarioItem } from '@/types/api'

export interface GrupoSecretaria {
  /** id da secretaria; "sem" para quem nao tem secretaria (acesso do municipio inteiro). */
  chave: string
  nome: string
  usuarios: UsuarioItem[]
}

export const SEM_SECRETARIA = 'Município (todas as secretarias)'

/**
 * Agrupa os usuarios por secretaria: grupos em ordem alfabetica, "Município" por ultimo e, dentro de cada grupo,
 * a ordem original (a API ja ordena por nome). Secretaria que nao veio na lista (inativa ou removida) ganha um
 * rotulo neutro em vez de sumir.
 */
export function agruparPorSecretaria(usuarios: UsuarioItem[], secretarias: SecretariaItem[]): GrupoSecretaria[] {
  const nomes = new Map(secretarias.map((s) => [s.id, s.nome]))
  const grupos = new Map<string, GrupoSecretaria>()
  for (const u of usuarios) {
    const chave = u.secretariaId ?? 'sem'
    let g = grupos.get(chave)
    if (!g) {
      g = { chave, nome: u.secretariaId ? (nomes.get(u.secretariaId) ?? 'Secretaria não listada') : SEM_SECRETARIA, usuarios: [] }
      grupos.set(chave, g)
    }
    g.usuarios.push(u)
  }
  return [...grupos.values()].sort((a, b) => {
    if (a.chave === 'sem') return 1
    if (b.chave === 'sem') return -1
    return a.nome.localeCompare(b.nome, 'pt-BR')
  })
}
