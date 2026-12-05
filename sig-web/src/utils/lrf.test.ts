import { describe, expect, it } from 'vitest'
import { classificarLrf, limitesLrf } from '@/utils/lrf'

describe('LRF: limites e classificacao', () => {
  const l = limitesLrf() // 54% / 90% / 95%

  it('deriva alerta e prudencial do limite (48,6% e 51,3% da RCL)', () => {
    expect(l).toEqual({ limite: 54, alerta: 48.6, prudencial: 51.3 })
  })

  it.each([
    [40, 'ok'],
    [48.6, 'ok'], // "acima" de 90%: exatamente 90% ainda nao alerta
    [48.61, 'alerta'],
    [51.3, 'alerta'],
    [51.31, 'prudencial'],
    [54, 'prudencial'], // no limite nao e excesso
    [54.01, 'excedido'],
    [60, 'excedido'],
  ])('%s%% da RCL -> %s', (percentual, esperado) => {
    expect(classificarLrf(percentual, l)).toBe(esperado)
  })

  it('respeita limite configurado por municipio', () => {
    const outro = limitesLrf(50, 90, 95)
    expect(classificarLrf(50.5, outro)).toBe('excedido')
  })
})
