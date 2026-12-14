import type { ProjecaoMinimo, ProjecaoPessoal, RadarItem, RiscoFiscal } from '@/types/api'

/** Classes do selo de risco (literais: o Tailwind so gera o que le inteiro). */
export const BADGE_RISCO: Record<RiscoFiscal, string> = {
  SEGURO: 'badge-sucesso',
  ATENCAO: 'badge-alerta',
  CRITICO: 'badge-critico',
}

export const ROTULO_RISCO: Record<RiscoFiscal, string> = {
  SEGURO: 'Sem risco',
  ATENCAO: 'Atenção',
  CRITICO: 'Crítico',
}

/** Aviso por risco, no estilo editorial: filete esquerdo grosso (grafite, laranja ou vermelho) e fundo chapado. */
export const CAIXA_RISCO: Record<RiscoFiscal, string> = {
  SEGURO: 'border-slate-300 border-l-slate-500 dark:border-slate-700 dark:border-l-slate-500',
  ATENCAO: 'border-slate-300 border-l-orange-600 dark:border-slate-700 dark:border-l-orange-500',
  CRITICO: 'border-slate-300 border-l-red-700 dark:border-slate-700 dark:border-l-red-500',
}

/** Posicao (0-100) do aplicado e do minimo numa barra cuja escala vai ate 125% do maior dos dois. */
export function posicoesDaBarra(minimoPct: number, aplicadoPct: number): { aplicado: number; minimo: number } {
  const escala = Math.max(minimoPct, aplicadoPct, 1) * 1.25
  return { aplicado: Math.min((aplicadoPct / escala) * 100, 100), minimo: Math.min((minimoPct / escala) * 100, 100) }
}

/** Selo curto da LRF: "Rompe o prudencial em 4 meses", "Limite excedido", "Dentro do limite". */
export function seloPessoal(p: ProjecaoPessoal): string {
  if (p.nivelAtual === 'EXCEDIDO') return 'Limite legal excedido'
  if (p.nivelAtual === 'PRUDENCIAL') return 'Acima do prudencial'
  const m = p.prudencial.meses
  if (m !== null && m > 0 && p.risco !== 'SEGURO') return `Prudencial em ${m} ${m === 1 ? 'mês' : 'meses'}`
  return p.risco === 'SEGURO' ? 'Dentro do limite' : 'Em alerta'
}

/** Selo curto de um minimo: "Cumprido", "Margem curta", "Faltam 4,0 p.p.". */
export function seloMinimo(m: ProjecaoMinimo): string {
  if (m.situacao === 'CUMPRIDO') return 'Cumprido'
  if (m.situacao === 'MARGEM_CURTA') return 'Margem curta'
  return `Faltam ${m.faltaPp.toLocaleString('pt-BR', { minimumFractionDigits: 1, maximumFractionDigits: 2 })} p.p.`
}

/** Do mais grave ao menos: CRITICO, ATENCAO, SEGURO. */
export const ORDEM_RISCO: RiscoFiscal[] = ['CRITICO', 'ATENCAO', 'SEGURO']
export const porGravidade = <T extends { risco: RiscoFiscal }>(itens: T[]): T[] =>
  [...itens].sort((a, b) => ORDEM_RISCO.indexOf(a.risco) - ORDEM_RISCO.indexOf(b.risco))

/** Pior risco do conjunto (nulo quando nao ha nada para avaliar). */
export function piorRisco(riscos: RiscoFiscal[]): RiscoFiscal | null {
  for (const r of ORDEM_RISCO) if (riscos.includes(r)) return r
  return null
}

// ---- radar ----
export const BADGE_PRIORIDADE: Record<RadarItem['prioridade'], string> = {
  CRITICA: 'badge-critico',
  ALTA: 'badge-alerta',
  MEDIA: 'badge-neutro',
}

export const ROTULO_PRIORIDADE: Record<RadarItem['prioridade'], string> = { CRITICA: 'Crítica', ALTA: 'Alta', MEDIA: 'Média' }

/** Texto do botao do radar: com processo aberto, a decisao e no Modo Despacho; sem ele, abre o contrato para renovar. */
export function acaoDoRadar(item: Pick<RadarItem, 'processoId'>): { rotulo: string; destino: 'despacho' | 'contrato' } {
  return item.processoId
    ? { rotulo: 'Iniciar renovação', destino: 'despacho' }
    : { rotulo: 'Abrir contrato', destino: 'contrato' }
}
