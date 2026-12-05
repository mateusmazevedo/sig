import type { ProblemDetail } from '@/types/api'
import { formatarMoeda } from '@/utils/format'

/** Garante um ProblemDetail mesmo quando a resposta nao e RFC 7807 (proxy, HTML de erro, rede fora). */
export function normalizarProblema(data: unknown, status: number): ProblemDetail {
  if (data && typeof data === 'object' && 'status' in data) {
    return data as ProblemDetail
  }
  return { status, title: 'Erro', detail: undefined }
}

const numero = (v: unknown): number | null => (typeof v === 'number' && Number.isFinite(v) ? v : null)

/**
 * Mensagem para o usuario final a partir do codigo estavel do backend. Os codigos sao contrato
 * da API (ApiExceptionHandler / services); o texto livre do servidor so entra como ultimo recurso.
 */
export function mensagemParaUsuario(p: ProblemDetail): string {
  const d = p.detalhes ?? {}

  switch (p.codigo) {
    case 'LIMITE_ADITIVO_EXCEDIDO': {
      const saldo = numero(d.saldoDisponivel)
      const limite = numero(d.limiteAcrescimo)
      const usado = numero(d.acrescimoAcumulado)
      const pedido = numero(d.solicitado)
      const partes = ['Este aditivo ultrapassa o limite legal de acréscimo do contrato (Lei 14.133/21, art. 125).']
      if (saldo !== null) partes.push(`Saldo disponível: ${formatarMoeda(saldo)}.`)
      if (pedido !== null) partes.push(`Solicitado: ${formatarMoeda(pedido)}.`)
      if (limite !== null && usado !== null) {
        partes.push(`Limite: ${formatarMoeda(limite)}, já utilizado: ${formatarMoeda(usado)}.`)
      }
      return partes.join(' ')
    }
    case 'REGRA_VIOLADA_NO_BANCO':
      return p.detail ?? 'O pedido viola uma regra de negócio.'
    case 'CONTRATO_NAO_VIGENTE':
      return 'O contrato não está vigente.'
    case 'CONTRATO_VENCIDO':
      return 'O contrato já terminou: o aditivo precisa ser formalizado durante a vigência.'
    case 'VIGENCIA_MAXIMA_EXCEDIDA':
      return p.detail ?? 'A prorrogação ultrapassa a vigência máxima legal do contrato.'
    case 'CREDENCIAIS_INVALIDAS':
      return 'E-mail ou senha incorretos.'
    case 'CONTA_BLOQUEADA': {
      const s = numero(p.tentarNovamenteEmSegundos)
      const minutos = s === null ? null : Math.max(1, Math.ceil(s / 60))
      return minutos === null
        ? 'Muitas tentativas. Aguarde alguns minutos e tente novamente.'
        : `Muitas tentativas. Tente novamente em ${minutos} ${minutos === 1 ? 'minuto' : 'minutos'}.`
    }
    case 'SESSAO_INVALIDA':
      return 'Sua sessão terminou. Entre novamente.'
    case 'TENANT_AUSENTE':
      return 'Sua conta não está vinculada a um município. Procure o administrador do sistema.'
    case 'ACESSO_NEGADO':
      return p.detail && p.detail !== 'Acesso negado' ? p.detail : 'Você não tem permissão para esta ação.'
    case 'EDICAO_CONCORRENTE':
      return 'Outra pessoa alterou este registro. Recarregue a tela e tente de novo.'
    default:
      return p.detail ?? 'Não foi possível concluir a operação.'
  }
}
