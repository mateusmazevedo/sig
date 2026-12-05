import { api } from '@/services/api'
import type { AditivoItem, ContratoItem, Pagina, StatusContrato } from '@/types/api'

const BASE = '/api/v1/contratos'

export interface FiltroContratos {
  status?: StatusContrato
  pagina?: number
  tamanho?: number
  /** Ordenacao do Spring Data (ex.: "vigenciaFimAtual,asc"). Padrao do backend: vencimento mais proximo primeiro. */
  ordenacao?: string
}

/** Lista paginada (base 0). Sem filtro, o backend ordena pelo vencimento mais proximo. */
export const listarContratos = (f: FiltroContratos = {}, silent = false) =>
  api
    .get<Pagina<ContratoItem>>(BASE, {
      params: {
        status: f.status || undefined,
        page: f.pagina ?? 0,
        size: f.tamanho ?? 20,
        sort: f.ordenacao,
      },
      silent,
    })
    .then((r) => r.data)

export const buscarContrato = (id: string, silent = false) =>
  api.get<ContratoItem>(`${BASE}/${encodeURIComponent(id)}`, { silent }).then((r) => r.data)

export const listarAditivos = (id: string, silent = false) =>
  api.get<AditivoItem[]>(`${BASE}/${encodeURIComponent(id)}/aditivos`, { silent }).then((r) => r.data)
