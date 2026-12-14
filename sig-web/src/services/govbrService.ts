import { api } from '@/services/api'
import type { LoteAssinatura } from '@/types/api'

/** O Gov.br esta pronto neste ambiente? Sem ele a tela cai no lote local (Caixa de Despachos). */
export const govBrDisponivel = () =>
  api.get<{ disponivel: boolean }>('/api/v1/assinatura/govbr/status', { silent: true }).then((r) => r.data.disponivel).catch(() => false)

/** URL de autorizacao do Gov.br para o lote (o state do backend amarra municipio + lote). */
export const obterUrlAutorizacao = (loteId: string) =>
  api.post<{ authorization_uri: string }>('/api/v1/assinatura/govbr/autorizacao', { loteId }, { silent: true }).then((r) => r.data.authorization_uri)

/**
 * Retorno do Gov.br: o backend troca o code, autoriza o lote, envia ao Gov.br, valida o PKCS#7 de cada documento
 * (assinatura + cadeia ICP-Brasil) e so entao marca ASSINADO. A resposta e o lote ja concluido. Pode demorar.
 */
export const consolidarAssinatura = (code: string, state: string) =>
  api.post<LoteAssinatura>('/api/v1/assinatura/govbr/consolidar', { code, state }, { silent: true, timeout: 90_000 }).then((r) => r.data)

/** Para onde voltar depois do Gov.br (guardado so na aba, antes de sair do app). */
const CHAVE_RETORNO = 'sig:govbr:retorno'
export const guardarRetorno = (caminho: string) => sessionStorage.setItem(CHAVE_RETORNO, caminho)
export function consumirRetorno(): string | null {
  const c = sessionStorage.getItem(CHAVE_RETORNO)
  sessionStorage.removeItem(CHAVE_RETORNO)
  // so caminhos internos: nunca um endereco externo vindo do storage
  return c && c.startsWith('/') && !c.startsWith('//') ? c : null
}

/** Rotulo legivel do motivo de falha de um item (codigos do backend). */
export function motivoDaAssinatura(motivo: string | null): string {
  switch (motivo) {
    case 'ASSINATURA_INVALIDA': return 'a assinatura não confere com o documento'
    case 'CADEIA_ICP_INVALIDA': return 'o certificado não é válido na cadeia ICP-Brasil'
    case 'SEM_PACOTE': return 'o Gov.br não devolveu a assinatura'
    case 'GOVBR_FALHA_ENVIO': return 'o Gov.br não aceitou o envio'
    case 'DOCUMENTO_ALTERADO': return 'o documento mudou depois de enfileirado'
    case 'RISCO_VERMELHO': return 'o Escudo de Risco barrou o processo'
    default: return motivo ? `motivo ${motivo}` : 'motivo não informado'
  }
}
