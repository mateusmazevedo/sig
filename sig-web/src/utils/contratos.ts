import type { ComprovanteItem, NivelAlertaAditivo, StatusAditivo, StatusComprovante, StatusContrato, TipoAditivo, TipoComprovante } from '@/types/api'

/** "2026-03-01" -> "01/03/2026". Sem passar por Date: o dia nao muda por fuso. */
export function formatarDataIso(iso: string | null | undefined): string {
  if (!iso) return '—'
  const [ano, mes, dia] = iso.slice(0, 10).split('-')
  return ano && mes && dia ? `${dia}/${mes}/${ano}` : iso
}

/** Texto do vencimento. Negativo = ja passou da data final sem encerramento. */
export function rotuloVencimento(dias: number): string {
  if (dias < 0) return `Vencido há ${Math.abs(dias)} ${Math.abs(dias) === 1 ? 'dia' : 'dias'}`
  if (dias === 0) return 'Vence hoje'
  return `Vence em ${dias} ${dias === 1 ? 'dia' : 'dias'}`
}

/** Tom do vencimento: vermelho ate 30 dias (ou ja vencido), ambar ate 60, neutro depois. */
export function tomVencimento(dias: number): 'critico' | 'atencao' | 'normal' {
  if (dias <= 30) return 'critico'
  if (dias <= 60) return 'atencao'
  return 'normal'
}

export const ROTULO_STATUS_CONTRATO: Record<StatusContrato, string> = {
  RASCUNHO: 'Rascunho',
  VIGENTE: 'Vigente',
  SUSPENSO: 'Suspenso',
  ENCERRADO: 'Encerrado',
  RESCINDIDO: 'Rescindido',
}

export const ROTULO_NIVEL_ADITIVO: Record<NivelAlertaAditivo, string> = {
  NORMAL: 'Saldo normal',
  ATENCAO: 'Atenção ao limite',
  CRITICO: 'Limite crítico',
  ESGOTADO: 'Limite esgotado',
}

export const ROTULO_TIPO_ADITIVO: Record<TipoAditivo, string> = {
  ACRESCIMO: 'Acréscimo de valor',
  SUPRESSAO: 'Supressão de valor',
  PRORROGACAO: 'Prorrogação de prazo',
  REEQUILIBRIO: 'Reequilíbrio econômico',
}

export const ROTULO_STATUS_ADITIVO: Record<StatusAditivo, string> = {
  RASCUNHO: 'Rascunho',
  VIGENTE: 'Vigente',
  CANCELADO: 'Cancelado',
}

export const ROTULO_COMPROVANTE: Record<TipoComprovante, { nome: string; descricao: string }> = {
  GFIP: { nome: 'GFIP', descricao: 'Guia de recolhimento do FGTS e informações à Previdência' },
  INSS: { nome: 'INSS', descricao: 'Guia da Previdência Social (GPS)' },
  FGTS: { nome: 'FGTS', descricao: 'Comprovante de recolhimento do Fundo de Garantia' },
}

export const ROTULO_STATUS_COMPROVANTE: Record<StatusComprovante, string> = {
  PENDENTE: 'Aguardando envio',
  ENVIADO: 'Aguardando validação',
  VALIDADO: 'Validado',
  REJEITADO: 'Rejeitado',
}

/** Ordem fixa de exibicao: a mesma em toda a tela, independente da ordem que a API devolver. */
export const ORDEM_COMPROVANTES: TipoComprovante[] = ['GFIP', 'INSS', 'FGTS']

export function ordenarComprovantes(lista: ComprovanteItem[]): ComprovanteItem[] {
  return [...lista].sort((a, b) => ORDEM_COMPROVANTES.indexOf(a.tipo) - ORDEM_COMPROVANTES.indexOf(b.tipo))
}

/** Competencia no formato que a API espera (yyyy-MM), no mes local de quem usa. */
export function competenciaAtual(agora: Date = new Date()): string {
  return `${agora.getFullYear()}-${String(agora.getMonth() + 1).padStart(2, '0')}`
}

/** "2026-03" -> "mar/2026", para mostrar. */
export function rotuloCompetencia(competencia: string): string {
  const [ano, mes] = competencia.split('-')
  const nomes = ['jan', 'fev', 'mar', 'abr', 'mai', 'jun', 'jul', 'ago', 'set', 'out', 'nov', 'dez']
  return `${nomes[Number(mes) - 1] ?? mes}/${ano}`
}

/** Proporcao do acrescimo ja usado sobre o limite legal, limitada a 0..100 (para a barra). */
export function percentualDoLimite(acumulado: number, limite: number): number {
  if (limite <= 0) return 0
  return Math.min(100, Math.max(0, (acumulado / limite) * 100))
}
