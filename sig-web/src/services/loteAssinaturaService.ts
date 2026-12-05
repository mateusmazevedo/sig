import { api } from '@/services/api'
import type { LoteAssinatura } from '@/types/api'

// silent: o painel do lote mostra o erro com o detalhe de cada processo; o alerta global nao duplica.
export const criarLoteAssinatura = (processoIds: string[]) =>
  api
    .post<LoteAssinatura>('/api/v1/lotes-assinatura', { processoIds }, { silent: true })
    .then((r) => r.data)

/** MOCK local da autorizacao Gov.br: o backend conferir cada item (versao, hash, fila, Escudo) antes. */
export const autorizarLoteAssinatura = (loteId: string) =>
  api
    .post<LoteAssinatura>(`/api/v1/lotes-assinatura/${encodeURIComponent(loteId)}/autorizar`, undefined, { silent: true })
    .then((r) => r.data)
