import { describe, expect, it } from 'vitest'
import {
  competenciaAtual,
  formatarDataIso,
  ordenarComprovantes,
  percentualDoLimite,
  rotuloCompetencia,
  rotuloVencimento,
  tomVencimento,
} from '@/utils/contratos'
import type { ComprovanteItem } from '@/types/api'

describe('datas e vencimento', () => {
  it('formata yyyy-MM-dd sem deslocar o dia', () => {
    expect(formatarDataIso('2026-03-01')).toBe('01/03/2026')
    expect(formatarDataIso(null)).toBe('—')
  })

  it('texto do vencimento distingue vencido, hoje e futuro, com singular e plural', () => {
    expect(rotuloVencimento(-3)).toBe('Vencido há 3 dias')
    expect(rotuloVencimento(-1)).toBe('Vencido há 1 dia')
    expect(rotuloVencimento(0)).toBe('Vence hoje')
    expect(rotuloVencimento(1)).toBe('Vence em 1 dia')
    expect(rotuloVencimento(45)).toBe('Vence em 45 dias')
  })

  it('tom: ate 30 dias critico, ate 60 atencao, o resto normal', () => {
    expect(tomVencimento(10)).toBe('critico')
    expect(tomVencimento(30)).toBe('critico')
    expect(tomVencimento(31)).toBe('atencao')
    expect(tomVencimento(61)).toBe('normal')
  })
})

describe('competencia', () => {
  it('monta yyyy-MM com zero a esquerda', () => {
    expect(competenciaAtual(new Date(2026, 2, 15))).toBe('2026-03')
    expect(competenciaAtual(new Date(2026, 11, 1))).toBe('2026-12')
  })

  it('rotulo em portugues curto', () => {
    expect(rotuloCompetencia('2026-03')).toBe('mar/2026')
    expect(rotuloCompetencia('2026-12')).toBe('dez/2026')
  })
})

describe('comprovantes', () => {
  const item = (tipo: ComprovanteItem['tipo']) => ({ tipo }) as ComprovanteItem

  it('ordena sempre GFIP, INSS, FGTS, qualquer que seja a ordem da API', () => {
    const ordenados = ordenarComprovantes([item('FGTS'), item('GFIP'), item('INSS')])
    expect(ordenados.map((c) => c.tipo)).toEqual(['GFIP', 'INSS', 'FGTS'])
  })

  it('nao altera a lista original', () => {
    const original = [item('FGTS'), item('GFIP')]
    ordenarComprovantes(original)
    expect(original.map((c) => c.tipo)).toEqual(['FGTS', 'GFIP'])
  })
})

describe('limite de acrescimo', () => {
  it('calcula a proporcao e limita a 0..100', () => {
    expect(percentualDoLimite(50, 200)).toBe(25)
    expect(percentualDoLimite(300, 200)).toBe(100)
    expect(percentualDoLimite(-5, 200)).toBe(0)
    expect(percentualDoLimite(10, 0)).toBe(0)
  })
})
