import { api } from '@/services/api'
import type { LicitacaoItem, LicitacoesPainel } from '@/types/api'

/** Ciclo de compras (Lei 14.133). Dado do municipio: fora do cache offline. */
export const ROTA_LICITACOES = '/api/v1/licitacoes'

export const buscarLicitacoes = () => api.get<LicitacoesPainel>(ROTA_LICITACOES, { silent: true }).then((r) => r.data)

export const avancarLicitacao = (id: string, dados?: { valorHomologado?: number; contratoId?: string }) =>
  api.post<LicitacaoItem>(`${ROTA_LICITACOES}/${id}/avancar`, dados ?? {}).then((r) => r.data)

export interface NovaLicitacao {
  numero: string
  objeto: string
  modalidade: string
  valorEstimado: number
}

export const criarLicitacao = (dados: NovaLicitacao) => api.post<LicitacaoItem>(ROTA_LICITACOES, dados).then((r) => r.data)
