import { describe, expect, it } from 'vitest'
import type { ProjecaoMinimo, ProjecaoPessoal } from '@/types/api'
import { acaoDoRadar, piorRisco, porGravidade, posicoesDaBarra, seloMinimo, seloPessoal } from '@/utils/termometro'

const pessoal = (o: Partial<ProjecaoPessoal>): ProjecaoPessoal => ({
  competencia: '2026-11-01', percentualAtual: 49.5, tendenciaPpMes: 0.5, mesesAnalisados: 6, nivelAtual: 'ALERTA',
  prudencial: { limiarPct: 51.3, meses: 4, previsto: '2027-03-01' }, legal: { limiarPct: 54, meses: 10, previsto: '2027-09-01' },
  percentualEm6Meses: 52.5, risco: 'CRITICO', mensagem: '', ...o,
})
const minimo = (o: Partial<ProjecaoMinimo>): ProjecaoMinimo => ({
  area: 'Educação', fundamento: 'CF', minimoPct: 25, aplicadoPct: 21, faltaPp: 4, valorAAplicar: 4_000_000, valorPorMes: 666_667,
  mesesRestantes: 6, situacao: 'A_CUMPRIR', risco: 'ATENCAO', mensagem: '', ...o,
})

describe('seloPessoal', () => {
  it('diz em quantos meses rompe o prudencial', () => {
    expect(seloPessoal(pessoal({}))).toBe('Prudencial em 4 meses')
    expect(seloPessoal(pessoal({ prudencial: { limiarPct: 51.3, meses: 1, previsto: null } }))).toBe('Prudencial em 1 mês')
  })
  it('estados ja consumados e seguro', () => {
    expect(seloPessoal(pessoal({ nivelAtual: 'EXCEDIDO' }))).toBe('Limite legal excedido')
    expect(seloPessoal(pessoal({ nivelAtual: 'PRUDENCIAL' }))).toBe('Acima do prudencial')
    expect(seloPessoal(pessoal({ nivelAtual: 'OK', risco: 'SEGURO', prudencial: { limiarPct: 51.3, meses: null, previsto: null } }))).toBe('Dentro do limite')
  })
})

describe('seloMinimo', () => {
  it('cumprido, margem curta e quanto falta', () => {
    expect(seloMinimo(minimo({ situacao: 'CUMPRIDO' }))).toBe('Cumprido')
    expect(seloMinimo(minimo({ situacao: 'MARGEM_CURTA' }))).toBe('Margem curta')
    expect(seloMinimo(minimo({}))).toBe('Faltam 4,0 p.p.')
  })
})

describe('gravidade', () => {
  it('ordena do mais grave ao menos e acha o pior risco', () => {
    const l = porGravidade([{ risco: 'SEGURO' as const }, { risco: 'CRITICO' as const }, { risco: 'ATENCAO' as const }])
    expect(l.map((x) => x.risco)).toEqual(['CRITICO', 'ATENCAO', 'SEGURO'])
    expect(piorRisco(['SEGURO', 'ATENCAO'])).toBe('ATENCAO')
    expect(piorRisco([])).toBeNull()
  })
})

describe('acaoDoRadar', () => {
  it('com processo abre o Modo Despacho; sem processo abre o contrato', () => {
    expect(acaoDoRadar({ processoId: 'p1' })).toEqual({ rotulo: 'Iniciar renovação', destino: 'despacho' })
    expect(acaoDoRadar({ processoId: null })).toEqual({ rotulo: 'Abrir contrato', destino: 'contrato' })
  })
})

describe('posicoesDaBarra', () => {
  it('marca o minimo e o aplicado na mesma escala (125% do maior)', () => {
    const b = posicoesDaBarra(25, 20)
    expect(b.minimo).toBeCloseTo(80, 5)
    expect(b.aplicado).toBeCloseTo(64, 5)
    expect(posicoesDaBarra(15, 30).aplicado).toBeCloseTo(80, 5)
  })
  it('nunca passa de 100 e tolera zero', () => {
    expect(posicoesDaBarra(0, 0)).toEqual({ aplicado: 0, minimo: 0 })
  })
})
