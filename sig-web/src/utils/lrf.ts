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
  ok: { rotulo: 'Dentro do limite', cor: '#3b6350', corEscuro: '#6e9680', selo: 'text-slate-800 dark:text-slate-200' },
  alerta: { rotulo: 'Alerta: acima de 90% do limite', cor: '#b7791f', corEscuro: '#d69e2e', selo: 'text-slate-800 dark:text-slate-200' },
  prudencial: { rotulo: 'Limite prudencial', cor: '#c2570c', corEscuro: '#ea7a2a', selo: 'text-slate-800 dark:text-slate-200' },
  excedido: { rotulo: 'Limite excedido', cor: '#b91c1c', corEscuro: '#ef6b6b', selo: 'text-slate-800 dark:text-slate-200' },
}
