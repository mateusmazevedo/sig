import { api } from '@/services/api'
import type { BemPatrimonial, MovimentoPatrimonial } from '@/types/api'

const base = '/api/v1/patrimonio'

export const listarBens = (filtro: { q?: string; secretariaId?: string; situacao?: string } = {}) =>
  api
    .get<BemPatrimonial[]>(`${base}/bens`, {
      params: Object.fromEntries(Object.entries(filtro).filter(([, v]) => v)),
      silent: true,
    })
    .then((r) => r.data)

export const buscarBem = (id: string) =>
  api.get<BemPatrimonial>(`${base}/bens/${encodeURIComponent(id)}`, { silent: true }).then((r) => r.data)

export const listarMovimentosBem = (id: string) =>
  api.get<MovimentoPatrimonial[]>(`${base}/bens/${encodeURIComponent(id)}/movimentos`, { silent: true }).then((r) => r.data)

export const cadastrarBem = (corpo: {
  tombamento: string
  descricao: string
  categoria?: string
  valorAquisicao: number
  dataAquisicao: string
  secretariaId: string
  localFisico?: string
}) => api.post<{ id: string }>(`${base}/bens`, corpo).then((r) => r.data)

export const movimentarBem = (
  id: string,
  corpo: { tipo: 'TRANSFERENCIA' | 'BAIXA'; paraSecretariaId?: string; motivo: string },
) => api.post<MovimentoPatrimonial>(`${base}/bens/${encodeURIComponent(id)}/movimentos`, corpo).then((r) => r.data)
