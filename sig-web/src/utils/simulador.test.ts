import { describe, expect, it } from 'vitest'
import { nivelDoTermometro, normalizarPremissas, PREMISSAS_ZERADAS, temPremissa } from './simulador'

describe('simulador', () => {
  it('traduz o nivel do backend para o do termometro', () => {
    expect(nivelDoTermometro('PRUDENCIAL')).toBe('prudencial')
    expect(nivelDoTermometro('OK')).toBe('ok')
  })

  it('so ha o que comparar quando alguma premissa saiu do zero', () => {
    expect(temPremissa(PREMISSAS_ZERADAS)).toBe(false)
    expect(temPremissa({ ...PREMISSAS_ZERADAS, reajusteSalarialPct: 5 })).toBe(true)
    expect(temPremissa({ ...PREMISSAS_ZERADAS, novosServidores: 1 })).toBe(true)
    // meses de efeito sozinhos nao mudam nada
    expect(temPremissa({ ...PREMISSAS_ZERADAS, mesesDeEfeito: 6 })).toBe(false)
  })

  it('normaliza para as faixas aceitas pelo backend e troca lixo por zero', () => {
    const n = normalizarPremissas({
      reajusteSalarialPct: 500, novosServidores: 12.7, salarioMedioNovos: -5, quedaArrecadacaoPct: Number.NaN,
      mesesDeEfeito: 99, horizonteMeses: 0,
    })
    expect(n).toEqual({ reajusteSalarialPct: 100, novosServidores: 13, salarioMedioNovos: 0, quedaArrecadacaoPct: 0, mesesDeEfeito: 12, horizonteMeses: 1 })
  })
})
