import { describe, expect, it } from 'vitest'
import { ApiError } from '@/services/api'
import { mensagemDeFalhaDaCarga, resumoDaCarga, validarArquivo } from '@/utils/importacao'

describe('validarArquivo', () => {
  it('aceita xlsx e csv, em qualquer caixa', () => {
    expect(validarArquivo('folha.xlsx', 1000)).toBeNull()
    expect(validarArquivo('FOLHA.CSV', 1000)).toBeNull()
  })
  it('recusa extensao, vazio e tamanho excessivo', () => {
    expect(validarArquivo('folha.pdf', 1000)).toMatch(/xlsx ou \.csv/)
    expect(validarArquivo('folha.csv', 0)).toMatch(/vazio/)
    expect(validarArquivo('folha.csv', 11 * 1024 * 1024)).toMatch(/10 MB/)
  })
})

describe('resumoDaCarga', () => {
  it('conta linhas e erros no plural e no singular', () => {
    expect(resumoDaCarga({ importadas: 500, comErro: 2 })).toBe('500 linhas importadas com sucesso, 2 erros')
    expect(resumoDaCarga({ importadas: 1, comErro: 1 })).toBe('1 linha importada com sucesso, 1 erro')
    expect(resumoDaCarga({ importadas: 7, comErro: 0 })).toBe('7 linhas importadas com sucesso')
  })
})

describe('mensagemDeFalhaDaCarga', () => {
  const erro = (status: number) => new ApiError(status, { status } as never, 'x')
  it('403 explica que nada foi importado', () => {
    expect(mensagemDeFalhaDaCarga(erro(403))).toMatch(/Nada foi importado/)
  })
  it('erro desconhecido cai na mensagem generica', () => {
    expect(mensagemDeFalhaDaCarga(new Error('boom'))).toMatch(/Tente novamente/)
  })
})

describe('modulos de carga', () => {
  it('inclui caixa e minimos, com as colunas esperadas', async () => {
    const { MODULOS_CARGA, MODULOS_DO_MUNICIPIO } = await import('@/utils/importacao')
    const por = Object.fromEntries(MODULOS_CARGA.map((m) => [m.valor, m]))
    expect(por.CAIXA?.colunas).toEqual(['origem', 'vinculado', 'saldo'])
    expect(por.CAIXA?.opcionais).toEqual(['obrigacoes_a_pagar'])
    expect(por.MINIMOS?.colunas).toEqual(['area', 'fundamento', 'minimo_pct', 'aplicado_pct'])
    expect(MODULOS_DO_MUNICIPIO).toEqual(expect.arrayContaining(['ARRECADACAO', 'CAIXA', 'MINIMOS']))
    expect(MODULOS_DO_MUNICIPIO).not.toContain('FOLHA')
  })
})
