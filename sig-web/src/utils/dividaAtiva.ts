import type { DividaFatia, FaixaAtraso } from '@/types/api'

/** Faixas na ordem de gravidade (a mesma do backend) com rotulo e cor da barra: verde (recente) a vermelho (antiga). */
export const FAIXAS: { valor: FaixaAtraso; rotulo: string; barra: string }[] = [
  { valor: 'ATE_90_DIAS', rotulo: 'Até 90 dias', barra: 'bg-emerald-500' },
  { valor: '91_A_180_DIAS', rotulo: '91 a 180 dias', barra: 'bg-amber-400' },
  { valor: '181_A_365_DIAS', rotulo: '181 a 365 dias', barra: 'bg-orange-500' },
  { valor: 'ACIMA_365_DIAS', rotulo: 'Acima de 365 dias', barra: 'bg-red-600' },
]

const POR_FAIXA = new Map(FAIXAS.map((f) => [f.valor, f]))

export const rotuloFaixa = (f: string) => POR_FAIXA.get(f as FaixaAtraso)?.rotulo ?? f
export const corFaixa = (f: string) => POR_FAIXA.get(f as FaixaAtraso)?.barra ?? 'bg-slate-400'

/** Largura (0-100) de uma barra em relacao ao maior valor da lista; valor ou maximo zerados nao viram NaN. */
export function larguraRelativa(valor: number, maximo: number): number {
  if (!(maximo > 0) || !(valor > 0)) return 0
  return Math.min(100, Math.max(2, Math.round((valor / maximo) * 100)))
}

/** Situacao da inadimplencia do mes (lancado nao arrecadado): ate 15% tranquilo, ate 35% atencao, acima disso critico. */
export function tomInadimplencia(pct: number | null | undefined): 'neutro' | 'sucesso' | 'alerta' | 'critico' {
  if (pct == null) return 'neutro'
  if (pct <= 15) return 'sucesso'
  if (pct <= 35) return 'alerta'
  return 'critico'
}

/** Quanto da divida e antiga (mais de 1 ano): acima de 40% e sinal de cobranca que nao anda (e de prescricao). */
export function tomEnvelhecimento(acima365Pct: number): 'sucesso' | 'alerta' | 'critico' {
  if (acima365Pct <= 20) return 'sucesso'
  if (acima365Pct <= 40) return 'alerta'
  return 'critico'
}

/** Concentracao: os 3 maiores bairros com mais de 60% do saldo pedem cobranca dirigida. */
export function mensagemConcentracao(top3Pct: number, bairros: DividaFatia[]): string {
  const maiores = bairros.filter((b) => b.chave !== 'Demais bairros').slice(0, 3).map((b) => b.chave)
  if (maiores.length === 0) return 'Sem bairros informados.'
  const lista = maiores.length === 1 ? maiores[0] : `${maiores.slice(0, -1).join(', ')} e ${maiores[maiores.length - 1]}`
  return top3Pct > 60
    ? `${lista} concentram ${top3Pct.toLocaleString('pt-BR', { maximumFractionDigits: 1 })}% do saldo: vale cobrança dirigida.`
    : `${lista} somam ${top3Pct.toLocaleString('pt-BR', { maximumFractionDigits: 1 })}% do saldo; a dívida está distribuída.`
}

/** Linha empilhada de um tributo: as quatro faixas, cada uma com a participacao dentro do proprio tributo. */
export function empilhar(matriz: { tributo: string; faixa: FaixaAtraso; saldoAberto: number }[], tributo: string) {
  const doTributo = matriz.filter((c) => c.tributo === tributo)
  const total = doTributo.reduce((t, c) => t + c.saldoAberto, 0)
  return FAIXAS.map((f) => {
    const saldo = doTributo.find((c) => c.faixa === f.valor)?.saldoAberto ?? 0
    return { ...f, saldo, pct: total > 0 ? (saldo / total) * 100 : 0 }
  })
}
