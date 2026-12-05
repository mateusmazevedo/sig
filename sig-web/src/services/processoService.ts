import { api } from '@/services/api'
import type { LinhaDoTempoResposta, Pagina, ProcessoResumo } from '@/types/api'

export const buscarLinhaDoTempo = (id: string) =>
  api.get<LinhaDoTempoResposta>(`/api/v1/processos/${encodeURIComponent(id)}/linha-do-tempo`).then((r) => r.data)

export interface FiltroProcessos {
  tipo?: string
  status?: string
  pagina?: number
  tamanho?: number
}

/**
 * Painel de processos (base 0). Vem do mais urgente para o menos urgente: o backend ordena pelo prazo final
 * e deixa para o fim os processos sem prazo. O RLS restringe ao municipio do token.
 */
export const listarProcessos = (f: FiltroProcessos = {}, silent = false) =>
  api
    .get<Pagina<ProcessoResumo>>('/api/v1/processos', {
      params: { tipo: f.tipo || undefined, status: f.status || undefined, page: f.pagina ?? 0, size: f.tamanho ?? 20 },
      silent,
    })
    .then((r) => r.data)

/** Executa uma acao do fluxo (ENVIAR, EMITIR_PARECER...). Transicao inexistente = 422; sem o papel = 403. */
export const tramitar = (id: string, acao: string, motivo?: string) =>
  api
    .post<ProcessoResumo>(`/api/v1/processos/${encodeURIComponent(id)}/tramitar`, { acao, motivo: motivo ?? null })
    .then((r) => r.data)
