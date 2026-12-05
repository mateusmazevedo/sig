import { describe, expect, it } from 'vitest'
import { alternarPerfil, mesmosPerfis, ORDEM_PERFIS, PERFIL_INFO } from '@/utils/perfis'

describe('selecao de perfis', () => {
  it('marca e desmarca um perfil comum', () => {
    expect(alternarPerfil([], 'FISCAL')).toEqual(['FISCAL'])
    expect(alternarPerfil(['FISCAL'], 'PREFEITO')).toEqual(['FISCAL', 'PREFEITO'])
    expect(alternarPerfil(['FISCAL', 'PREFEITO'], 'FISCAL')).toEqual(['PREFEITO'])
  })

  it('terceirizada e exclusiva: escolher limpa os outros, e escolher outro tira a terceirizada', () => {
    expect(alternarPerfil(['FISCAL', 'PREFEITO'], 'TERCEIRIZADA')).toEqual(['TERCEIRIZADA'])
    expect(alternarPerfil(['TERCEIRIZADA'], 'FISCAL')).toEqual(['FISCAL'])
    expect(alternarPerfil(['TERCEIRIZADA'], 'TERCEIRIZADA')).toEqual([])
  })

  it('nao altera o array original', () => {
    const original = ['FISCAL'] as const
    alternarPerfil([...original], 'PREFEITO')
    expect(original).toEqual(['FISCAL'])
  })

  it('compara conjuntos sem depender da ordem', () => {
    expect(mesmosPerfis(['FISCAL', 'PREFEITO'], ['PREFEITO', 'FISCAL'])).toBe(true)
    expect(mesmosPerfis(['FISCAL'], ['FISCAL', 'PREFEITO'])).toBe(false)
    expect(mesmosPerfis(['FISCAL', 'SECRETARIO'], ['FISCAL', 'PREFEITO'])).toBe(false)
    expect(mesmosPerfis([], [])).toBe(true)
  })

  it('todo perfil tem estilo e ordem de exibicao (nada fica sem rotulo)', () => {
    for (const p of ORDEM_PERFIS) expect(PERFIL_INFO[p].rotulo).toBeTruthy()
    expect(new Set(ORDEM_PERFIS).size).toBe(Object.keys(PERFIL_INFO).length)
  })
})
