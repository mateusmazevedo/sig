import { describe, expect, it } from 'vitest'
import { clarear, contraste, corSobre, escurecer, FUNDO_ESCURO, hexParaRgb, paraFundoEscuro, paraTextoBranco, tripla } from '@/utils/color'

describe('cores do tema (white-label)', () => {
  it('converte #RRGGBB e #RGB', () => {
    expect(hexParaRgb('#0f766e')).toEqual([15, 118, 110])
    expect(hexParaRgb('#fff')).toEqual([255, 255, 255])
  })

  it('rejeita qualquer coisa que nao seja hexadecimal puro (o valor vem do servidor e vai ao CSS)', () => {
    for (const ruim of ['red', 'url(javascript:alert(1))', '#12345', '#gggggg', '0f766e', '', null, undefined]) {
      expect(hexParaRgb(ruim as string)).toBeNull()
    }
  })

  it('gera a tripla "r g b" usada pelo Tailwind', () => {
    expect(tripla([15, 118, 110])).toBe('15 118 110')
  })

  it('escolhe texto branco sobre fundo escuro e texto escuro sobre fundo claro', () => {
    expect(corSobre(hexParaRgb('#1e3a5f')!)).toEqual([255, 255, 255])
    expect(corSobre(hexParaRgb('#fde047')!)).toEqual([15, 23, 42]) // amarelo da prefeitura
  })

  it('o texto escolhido sempre atinge contraste AA (>= 4,5:1) nas cores tipicas', () => {
    for (const hex of ['#1e3a5f', '#0f766e', '#b91c1c', '#fde047', '#16a34a', '#7c3aed']) {
      const fundo = hexParaRgb(hex)!
      expect(contraste(fundo, corSobre(fundo))).toBeGreaterThanOrEqual(4.5)
    }
  })

  it('escurecer e clarear ficam dentro de 0-255', () => {
    const c = hexParaRgb('#0f766e')!
    for (const v of [...escurecer(c), ...clarear(c)]) {
      expect(v).toBeGreaterThanOrEqual(0)
      expect(v).toBeLessThanOrEqual(255)
    }
  })

  describe('variante para o modo escuro', () => {
    it('cores escuras (azul-marinho, verde-floresta) sao clareadas ate contrastar 4,5:1 com o fundo escuro', () => {
      for (const hex of ['#1e3a5f', '#14532d', '#312e81', '#7f1d1d', '#0f172a']) {
        const original = hexParaRgb(hex)!
        const ajustada = paraFundoEscuro(original)
        expect(contraste(ajustada, FUNDO_ESCURO)).toBeGreaterThanOrEqual(4.5)
        expect(ajustada.every((v, i) => v >= original[i]!)).toBe(true) // so clareia
      }
    })

    it('cores que ja contrastam ficam como estao', () => {
      for (const hex of ['#fde047', '#4ade80', '#d97706']) {
        const original = hexParaRgb(hex)!
        expect(paraFundoEscuro(original)).toEqual(original)
      }
    })

    it('preserva o matiz: o azul continua mais azul que vermelho', () => {
      const [r, , b] = paraFundoEscuro(hexParaRgb('#1e3a5f')!)
      expect(b).toBeGreaterThan(r)
    })

    it('o texto escolhido sobre a cor ajustada tambem atinge AA', () => {
      const fundo = paraFundoEscuro(hexParaRgb('#1e3a5f')!)
      expect(contraste(fundo, corSobre(fundo))).toBeGreaterThanOrEqual(4.5)
    })
  })

  describe('variante para o modo claro (texto branco sobre a cor)', () => {
    const BRANCO = [255, 255, 255] as [number, number, number]

    it('cores claras demais (amarelo, verde-limao, ambar) sao escurecidas ate o branco contrastar 4,5:1', () => {
      for (const hex of ['#fde047', '#a3e635', '#eab308', '#facc15', '#bef264']) {
        const original = hexParaRgb(hex)!
        const ajustada = paraTextoBranco(original)
        expect(contraste(ajustada, BRANCO)).toBeGreaterThanOrEqual(4.5)
        expect(ajustada.every((v, i) => v <= original[i]!)).toBe(true) // so escurece
      }
    })

    it('cores que ja seguram texto branco nao mudam', () => {
      for (const hex of ['#1e3a5f', '#0f766e', '#7f1d1d', '#312e81']) {
        const original = hexParaRgb(hex)!
        expect(paraTextoBranco(original)).toEqual(original)
      }
    })

    it('preserva o matiz: o amarelo continua mais vermelho/verde que azul', () => {
      const [r, g, b] = paraTextoBranco(hexParaRgb('#fde047')!)
      expect(r).toBeGreaterThan(b)
      expect(g).toBeGreaterThan(b)
    })

    it('o resultado ja e legivel com texto branco, entao o texto escolhido sobre ela e sempre branco', () => {
      const ajustada = paraTextoBranco(hexParaRgb('#fde047')!)
      expect(corSobre(ajustada)).toEqual(BRANCO)
    })

    it('claro e escuro sao simetricos: o amarelo serve ao escuro sem mudar e ao claro escurecido', () => {
      const amarelo = hexParaRgb('#fde047')!
      expect(paraFundoEscuro(amarelo)).toEqual(amarelo)
      expect(contraste(paraTextoBranco(amarelo), BRANCO)).toBeGreaterThanOrEqual(4.5)
    })
  })
})
