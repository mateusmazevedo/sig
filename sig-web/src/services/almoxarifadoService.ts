import { api } from '@/services/api'
import type { ItemAlmoxarifado, MovimentoAlmoxarifado } from '@/types/api'

const base = '/api/v1/almoxarifado'

export const listarItens = (q?: string) =>
  api.get<ItemAlmoxarifado[]>(`${base}/itens`, { params: q ? { q } : {}, silent: true }).then((r) => r.data)

export const buscarItem = (id: string) =>
  api.get<ItemAlmoxarifado>(`${base}/itens/${encodeURIComponent(id)}`, { silent: true }).then((r) => r.data)

export const listarMovimentos = (id: string) =>
  api.get<MovimentoAlmoxarifado[]>(`${base}/itens/${encodeURIComponent(id)}/movimentos`, { silent: true }).then((r) => r.data)

export const listarAlertasAlmox = () =>
  api.get<ItemAlmoxarifado[]>(`${base}/alertas`, { silent: true }).then((r) => r.data)

export const criarItemAlmox = (corpo: {
  codigo: string
  descricao: string
  unidade: string
  categoria?: string
  estoqueMinimo: number
}) => api.post<{ id: string }>(`${base}/itens`, corpo).then((r) => r.data)

export const movimentarItem = (
  id: string,
  corpo: { tipo: 'ENTRADA' | 'SAIDA'; quantidade: number; secretariaId?: string; documento?: string; observacao?: string },
) => api.post<MovimentoAlmoxarifado>(`${base}/itens/${encodeURIComponent(id)}/movimentos`, corpo).then((r) => r.data)
