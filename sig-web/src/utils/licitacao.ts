import type { EtapaLicitacao, LicitacaoItem } from '@/types/api'

/** Colunas do quadro, na ordem da Lei 14.133. */
export const ETAPAS_ORDEM: EtapaLicitacao[] = ['DFD', 'ETP', 'TERMO_REFERENCIA', 'PARECER_JURIDICO', 'EDITAL', 'JULGAMENTO', 'HOMOLOGACAO']

export const MODALIDADES: { valor: string; rotulo: string }[] = [
  { valor: 'PREGAO', rotulo: 'Pregão' },
  { valor: 'CONCORRENCIA', rotulo: 'Concorrência' },
  { valor: 'CONCURSO', rotulo: 'Concurso' },
  { valor: 'LEILAO', rotulo: 'Leilão' },
  { valor: 'DIALOGO_COMPETITIVO', rotulo: 'Diálogo competitivo' },
  { valor: 'DISPENSA', rotulo: 'Dispensa' },
  { valor: 'INEXIGIBILIDADE', rotulo: 'Inexigibilidade' },
]

export const rotuloModalidade = (v: string) => MODALIDADES.find((m) => m.valor === v)?.rotulo ?? v

/** Compras em andamento de cada etapa; as travadas vem primeiro e, entre elas, a mais antiga. */
export function agruparPorEtapa(itens: LicitacaoItem[]): Record<EtapaLicitacao, LicitacaoItem[]> {
  const mapa = Object.fromEntries(ETAPAS_ORDEM.map((e) => [e, [] as LicitacaoItem[]])) as Record<EtapaLicitacao, LicitacaoItem[]>
  for (const i of itens) if (i.situacao === 'EM_ANDAMENTO') mapa[i.etapa].push(i)
  for (const e of ETAPAS_ORDEM) {
    mapa[e].sort((a, b) => Number(b.travada) - Number(a.travada) || (b.diasNaEtapa ?? 0) - (a.diasNaEtapa ?? 0))
  }
  return mapa
}

/** "6,3 dias", "1 dia" ou "sem histórico". */
export function formatarDias(dias: number | null | undefined): string {
  if (dias === null || dias === undefined) return 'sem histórico'
  const txt = new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 1 }).format(dias)
  return `${txt} ${dias === 1 ? 'dia' : 'dias'}`
}
