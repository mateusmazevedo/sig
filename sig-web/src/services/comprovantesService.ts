import { api } from '@/services/api'
import type { ComprovanteItem, LiberacaoPagamento } from '@/types/api'

const BASE = '/api/v1/comprovantes'

/** Os tres comprovantes de uma competencia (yyyy-MM) de um contrato: GFIP, INSS e FGTS. */
export const listarComprovantes = (contratoId: string, competencia: string, silent = false) =>
  api
    .get<ComprovanteItem[]>(BASE, { params: { contratoId, competencia }, silent })
    .then((r) => r.data)

/** Abre a competencia: cria as pendencias (idempotente). Restrito a GESTOR_CONTRATO. */
export const abrirCompetencia = (contratoId: string, competencia: string) =>
  api
    .post<ComprovanteItem[]>(`${BASE}/competencias`, { contratoId, competencia })
    .then((r) => r.data)

/** Fiscal confirma o documento enviado (ENVIADO -> VALIDADO). */
export const validarComprovante = (id: string) =>
  api.post<ComprovanteItem>(`${BASE}/${encodeURIComponent(id)}/validar`).then((r) => r.data)

/** Fiscal recusa o documento, com motivo (ENVIADO -> REJEITADO). */
export const rejeitarComprovante = (id: string, motivo: string) =>
  api
    .post<ComprovanteItem>(`${BASE}/${encodeURIComponent(id)}/rejeitar`, { motivo })
    .then((r) => r.data)

/** Pergunta ao sistema se a nota da competencia pode ser liquidada. Calculado, nao ha botao de liberar. */
export const buscarLiberacao = (contratoId: string, competencia: string, silent = false) =>
  api
    .get<LiberacaoPagamento>(`${BASE}/liberacao`, { params: { contratoId, competencia }, silent })
    .then((r) => r.data)
