const brl = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' })
const brlCompacto = new Intl.NumberFormat('pt-BR', {
  style: 'currency',
  currency: 'BRL',
  notation: 'compact',
  maximumFractionDigits: 1,
})
const pct = new Intl.NumberFormat('pt-BR', { minimumFractionDigits: 1, maximumFractionDigits: 1 })

export const formatarMoeda = (v: number) => brl.format(v)
export const formatarMoedaCompacta = (v: number) => brlCompacto.format(v)
export const formatarPercentual = (v: number) => `${pct.format(v)}%`

/** "2026-03-01" -> "mar/2026" (sem passar por Date, que deslocaria o dia por fuso). */
export function formatarCompetencia(iso: string): string {
  const [ano, mes] = iso.split('-')
  const nomes = ['jan', 'fev', 'mar', 'abr', 'mai', 'jun', 'jul', 'ago', 'set', 'out', 'nov', 'dez']
  return `${nomes[Number(mes) - 1] ?? mes}/${ano}`
}

export const formatarHora = (d: Date) => d.toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' })

/** "2026-12-03T17:20:00Z" -> "03/12 às 14:20" (no fuso de quem ve). */
export function formatarDataHora(iso: string): string {
  const d = new Date(iso)
  const dia = d.toLocaleDateString('pt-BR', { day: '2-digit', month: '2-digit' })
  return `${dia} às ${formatarHora(d)}`
}
