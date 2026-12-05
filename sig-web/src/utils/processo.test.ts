import { describe, expect, it } from 'vitest'
import { formatarDuracao, rotuloFluxo } from '@/utils/processo'

const h = 3600
const d = 86400

describe('formatarDuracao', () => {
  it('menos de um minuto', () => {
    expect(formatarDuracao(0)).toBe('menos de 1 minuto')
    expect(formatarDuracao(59)).toBe('menos de 1 minuto')
    expect(formatarDuracao(-5)).toBe('menos de 1 minuto')
  })
  it('minutos, com singular e plural', () => {
    expect(formatarDuracao(60)).toBe('1 minuto')
    expect(formatarDuracao(35 * 60)).toBe('35 minutos')
  })
  it('horas e minutos', () => {
    expect(formatarDuracao(5 * h + 20 * 60)).toBe('5 horas e 20 minutos')
    expect(formatarDuracao(1 * h)).toBe('1 hora')
    expect(formatarDuracao(1 * h + 1 * 60)).toBe('1 hora e 1 minuto')
  })
  it('dias e horas: os minutos somem (ruido)', () => {
    expect(formatarDuracao(2 * d + 4 * h)).toBe('2 dias e 4 horas')
    expect(formatarDuracao(2 * d + 4 * h + 59 * 60)).toBe('2 dias e 4 horas')
    expect(formatarDuracao(1 * d)).toBe('1 dia')
    expect(formatarDuracao(1 * d + 1 * h)).toBe('1 dia e 1 hora')
    expect(formatarDuracao(3 * d)).toBe('3 dias')
  })
})

describe('rotuloFluxo', () => {
  it('conhecidos, com acento', () => {
    expect(rotuloFluxo('PARECER_JURIDICO')).toBe('Parecer jurídico')
    expect(rotuloFluxo('PROCURADORIA')).toBe('Procuradoria')
    expect(rotuloFluxo('EMITIR_PARECER')).toBe('Emitiu o parecer')
  })
  it('desconhecidos viram texto legivel', () => {
    expect(rotuloFluxo('ANALISE_ESPECIAL')).toBe('Analise especial')
    expect(rotuloFluxo('X')).toBe('X')
  })
})
