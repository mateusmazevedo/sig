import { api } from '@/services/api'
import type { FolhaServidorDetalhe, FolhaServidorPagina } from '@/types/api'

const base = '/api/v1/folha/servidores'

/** Competencias ("2026-10") com folha por servidor carregada, mais recente primeiro. */
export const listarCompetenciasServidor = () =>
  api.get<string[]>(`${base}/competencias`, { silent: true }).then((r) => r.data)

export const listarServidores = (competencia: string, secretaria?: string, pagina = 0, tamanho = 50) =>
  api
    .get<FolhaServidorPagina>(base, {
      params: { competencia, pagina, tamanho, ...(secretaria ? { secretaria } : {}) },
      silent: true,
    })
    .then((r) => r.data)

export const buscarServidor = (id: string) =>
  api.get<FolhaServidorDetalhe>(`${base}/${encodeURIComponent(id)}`, { silent: true }).then((r) => r.data)
