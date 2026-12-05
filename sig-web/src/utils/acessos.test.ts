import { describe, expect, it } from 'vitest'
import type { SecretariaItem, UsuarioItem } from '@/types/api'
import { agruparPorSecretaria, SEM_SECRETARIA } from '@/utils/acessos'

const sec = (id: string, nome: string): SecretariaItem => ({ id, codigo: id.toUpperCase(), nome, ativo: true })
const usr = (id: string, secretariaId: string | null): UsuarioItem =>
  ({ id, nome: id, email: `${id}@x.gov.br`, ativo: true, perfis: ['FISCAL'], secretariaId, deveTrocarSenha: false, criadoEm: '' }) as UsuarioItem

describe('agruparPorSecretaria', () => {
  const secretarias = [sec('s1', 'Saúde'), sec('s2', 'Educação')]

  it('agrupa por secretaria, em ordem alfabetica, com o municipio por ultimo', () => {
    const g = agruparPorSecretaria([usr('a', null), usr('b', 's1'), usr('c', 's2'), usr('d', 's1')], secretarias)
    expect(g.map((x) => x.nome)).toEqual(['Educação', 'Saúde', SEM_SECRETARIA])
    expect(g[1]!.usuarios.map((u) => u.id)).toEqual(['b', 'd'])
  })

  it('secretaria fora da lista nao some', () => {
    const g = agruparPorSecretaria([usr('a', 'zzz')], secretarias)
    expect(g[0]!.nome).toBe('Secretaria não listada')
  })

  it('lista vazia gera nenhum grupo', () => {
    expect(agruparPorSecretaria([], secretarias)).toEqual([])
  })
})
