export type Rgb = [number, number, number]

const HEX = /^#([0-9a-f]{6}|[0-9a-f]{3})$/i

/**
 * Converte "#RRGGBB" (ou "#RGB") em RGB. Qualquer outra coisa devolve null: o valor vem do
 * servidor e vai parar no CSS, entao so aceitamos o formato exato (nada de url(), expression() etc.).
 */
export function hexParaRgb(hex: string | null | undefined): Rgb | null {
  if (!hex || !HEX.test(hex)) return null
  let h = hex.slice(1)
  if (h.length === 3) h = [...h].map((c) => c + c).join('')
  const n = parseInt(h, 16)
  return [(n >> 16) & 255, (n >> 8) & 255, n & 255]
}

export function rgbParaHex([r, g, b]: Rgb): string {
  return '#' + [r, g, b].map((v) => Math.round(v).toString(16).padStart(2, '0')).join('')
}

/** "r g b": o formato que o Tailwind combina com <alpha-value>. */
export function tripla([r, g, b]: Rgb): string {
  return `${Math.round(r)} ${Math.round(g)} ${Math.round(b)}`
}

/** Mistura `cor` com `alvo`; fator 0 = cor, 1 = alvo. */
export function misturar(cor: Rgb, alvo: Rgb, fator: number): Rgb {
  return cor.map((v, i) => v + (alvo[i]! - v) * fator) as Rgb
}

const PRETO: Rgb = [0, 0, 0]
const BRANCO: Rgb = [255, 255, 255]
const TINTA: Rgb = [15, 23, 42] // slate-900

/** Luminancia relativa (WCAG 2.x). */
export function luminancia([r, g, b]: Rgb): number {
  const [R, G, B] = [r, g, b].map((v) => {
    const c = v / 255
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4
  }) as [number, number, number]
  return 0.2126 * R + 0.7152 * G + 0.0722 * B
}

export function contraste(a: Rgb, b: Rgb): number {
  const [claro, escuro] = [luminancia(a), luminancia(b)].sort((x, y) => y - x) as [number, number]
  return (claro + 0.05) / (escuro + 0.05)
}

/** Cor de texto legivel sobre o fundo: branco ou tinta escura, a que tiver maior contraste. */
export function corSobre(fundo: Rgb): Rgb {
  return contraste(fundo, BRANCO) >= contraste(fundo, TINTA) ? BRANCO : TINTA
}

export const escurecer = (cor: Rgb, fator = 0.25) => misturar(cor, PRETO, fator)
export const clarear = (cor: Rgb, fator = 0.9) => misturar(cor, BRANCO, fator)

/** slate-900: a superficie dos cartoes no modo escuro. E contra ela que se garante o contraste. */
export const FUNDO_ESCURO: Rgb = [15, 23, 42]

/**
 * Clareia `cor` (misturando com branco, aos poucos) so ate atingir o contraste minimo contra o fundo escuro.
 * Preserva ao maximo o matiz da prefeitura: um azul-marinho vira um azul-aco legivel, nao um branco.
 * Cores que ja contrastam o bastante nao mudam. 4,5:1 e o minimo WCAG AA para texto.
 */
export function paraFundoEscuro(cor: Rgb, fundo: Rgb = FUNDO_ESCURO, minimo = 4.5): Rgb {
  for (let i = 0; i <= 20; i++) {
    const candidata = misturar(cor, BRANCO, i * 0.05)
    if (contraste(candidata, fundo) >= minimo) return candidata
  }
  return BRANCO
}

/**
 * Espelho de paraFundoEscuro para o MODO CLARO: escurece `cor` (misturando com preto, aos poucos) so ate o
 * texto BRANCO sobre ela atingir o contraste minimo. Amarelo e verde-limao, que nao seguram texto branco,
 * viram um ocre/oliva legivel; cores que ja contrastam (azul-marinho, verde-floresta) nao mudam.
 * Serve tambem para a cor usada como TEXTO sobre fundo branco (links, icones), que tem o mesmo requisito.
 */
export function paraTextoBranco(cor: Rgb, minimo = 4.5): Rgb {
  for (let i = 0; i <= 20; i++) {
    const candidata = misturar(cor, PRETO, i * 0.05)
    if (contraste(candidata, BRANCO) >= minimo) return candidata
  }
  return PRETO
}
