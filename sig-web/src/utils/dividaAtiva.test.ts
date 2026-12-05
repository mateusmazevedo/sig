import { describe, expect, it } from 'vitest'
import { corFaixa, empilhar, larguraRelativa, mensagemConcentracao, rotuloFaixa, tomEnvelhecimento, tomInadimplencia } from '@/utils/dividaAtiva'
import type { DividaFatia } from '@/types/api'

const fatia = (chave: string): DividaFatia => ({ chave, inscricoes: 1, saldoAberto: 1, recuperado: 0, participacaoPct: 0, recuperacaoPct: 0 })

describe('larguraRelativa', () => {
  it('proporcional ao maior, com piso para a barra nao sumir', () => {
    expect(larguraRelativa(50, 100)).toBe(50)
    expect(larguraRelativa(100, 100)).toBe(100)
    expect(larguraRelativa(0.1, 100)).toBe(2)
  })
  it('zero e maximo zerado nao viram NaN', () => {
    expect(larguraRelativa(0, 100)).toBe(0)
    expect(larguraRelativa(10, 0)).toBe(0)
    expect(larguraRelativa(Number.NaN, 10)).toBe(0)
  })
})

describe('tons de risco', () => {
  it('inadimplencia: nula e neutra; ate 15 sucesso; ate 35 alerta; acima critico', () => {
    expect(tomInadimplencia(null)).toBe('neutro')
    expect(tomInadimplencia(undefined)).toBe('neutro')
    expect(tomInadimplencia(15)).toBe('sucesso')
    expect(tomInadimplencia(15.1)).toBe('alerta')
    expect(tomInadimplencia(35)).toBe('alerta')
    expect(tomInadimplencia(50.3)).toBe('critico')
  })
  it('envelhecimento da divida (acima de 365 dias)', () => {
    expect(tomEnvelhecimento(20)).toBe('sucesso')
    expect(tomEnvelhecimento(30)).toBe('alerta')
    expect(tomEnvelhecimento(41)).toBe('critico')
  })
})

describe('faixas', () => {
  it('rotulo e cor; codigo desconhecido cai no proprio texto e cinza', () => {
    expect(rotuloFaixa('ACIMA_365_DIAS')).toBe('Acima de 365 dias')
    expect(corFaixa('ATE_90_DIAS')).toBe('bg-emerald-500')
    expect(rotuloFaixa('XYZ')).toBe('XYZ')
    expect(corFaixa('XYZ')).toBe('bg-slate-400')
  })
  it('empilhar: sempre as quatro faixas em ordem, com a participacao dentro do tributo', () => {
    const linha = empilhar([
      { tributo: 'IPTU', faixa: 'ACIMA_365_DIAS', saldoAberto: 600 },
      { tributo: 'IPTU', faixa: 'ATE_90_DIAS', saldoAberto: 200 },
      { tributo: 'ISS', faixa: 'ATE_90_DIAS', saldoAberto: 999 },
    ], 'IPTU')
    expect(linha.map((f) => f.valor)).toEqual(['ATE_90_DIAS', '91_A_180_DIAS', '181_A_365_DIAS', 'ACIMA_365_DIAS'])
    expect(linha.map((f) => f.pct)).toEqual([25, 0, 0, 75])
    expect(empilhar([], 'IPTU').every((f) => f.pct === 0)).toBe(true)
  })
})

describe('mensagemConcentracao', () => {
  it('acima de 60%: pede cobranca dirigida e lista os maiores bairros', () => {
    const m = mensagemConcentracao(72.4, [fatia('Centro'), fatia('Vila Nova'), fatia('Porto'), fatia('Demais bairros')])
    expect(m).toContain('Centro, Vila Nova e Porto')
    expect(m).toContain('72,4%')
    expect(m).toContain('cobrança dirigida')
  })
  it('abaixo de 60%: distribuida; sem bairros: aviso', () => {
    expect(mensagemConcentracao(40, [fatia('Centro')])).toContain('distribuída')
    expect(mensagemConcentracao(0, [])).toBe('Sem bairros informados.')
  })
})
