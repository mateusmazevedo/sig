/**
 * Classificacao da despesa com pessoal (LRF, Executivo municipal). Tudo em % da RCL.
 *  - alerta:     acima de 90% do limite  (art. 59, par. 1o, II)   => 48,6% quando o limite e 54%
 *  - prudencial: acima de 95% do limite  (art. 22, par. unico)    => 51,3%
 *  - excedido:   acima do limite         (art. 20, III, b)        => 54%
 */
export type NivelLrf = 'ok' | 'alerta' | 'prudencial' | 'excedido'

export interface LimitesLrf {
  limite: number
  alerta: number
  prudencial: number
}

const arredondar2 = (n: number) => Math.round(n * 100) / 100

export function limitesLrf(limitePct = 54, alertaPct = 90, prudencialPct = 95): LimitesLrf {
  return {
    limite: limitePct,
    alerta: arredondar2((limitePct * alertaPct) / 100),
    prudencial: arredondar2((limitePct * prudencialPct) / 100),
  }
}

export function classificarLrf(percentual: number, l: LimitesLrf): NivelLrf {
  if (percentual > l.limite) return 'excedido'
  if (percentual > l.prudencial) return 'prudencial'
  if (percentual > l.alerta) return 'alerta'
  return 'ok'
}

export interface EstiloNivel {
  rotulo: string
  /** Cor do grafico (hex: o ECharts nao le classes do Tailwind). */
  cor: string
  /** A mesma cor, mais luminosa, para o fundo escuro (as -600 ficam apagadas sobre slate-900). */
  corEscuro: string
  /** Classes do selo de status (texto + fundo; nunca so cor). */
  selo: string
}

export const ESTILO_NIVEL: Record<NivelLrf, EstiloNivel> = {
  ok: { rotulo: 'Dentro do limite', cor: '#16a34a', corEscuro: '#4ade80', selo: 'bg-green-100 dark:bg-green-500/20 text-green-900 dark:text-green-200' },
  alerta: { rotulo: 'Alerta: acima de 90% do limite', cor: '#eab308', corEscuro: '#facc15', selo: 'bg-yellow-100 dark:bg-yellow-500/20 text-yellow-900 dark:text-yellow-200' },
  prudencial: { rotulo: 'Limite prudencial', cor: '#f97316', corEscuro: '#fb923c', selo: 'bg-orange-100 dark:bg-orange-500/20 text-orange-900 dark:text-orange-200' },
  excedido: { rotulo: 'Limite excedido', cor: '#dc2626', corEscuro: '#f87171', selo: 'bg-red-100 dark:bg-red-500/20 text-red-900 dark:text-red-200' },
}
