import { api } from '@/services/api'
import type { AnexoProcesso } from '@/types/api'

const base = (id: string) => `/api/v1/processos/${encodeURIComponent(id)}/anexos`

export const listarAnexos = (processoId: string) => api.get<AnexoProcesso[]>(base(processoId), { silent: true }).then((r) => r.data)

/** Envia o arquivo (multipart, campo "arquivo"). 422 traz o motivo (tipo, tamanho, limite) no corpo do problema. */
export function enviarAnexo(processoId: string, arquivo: File): Promise<AnexoProcesso> {
  const corpo = new FormData()
  corpo.append('arquivo', arquivo)
  return api.post<AnexoProcesso>(base(processoId), corpo, { timeout: 60_000 }).then((r) => r.data)
}

/**
 * Conteudo do anexo como Blob (a requisicao leva o JWT, por isso nao e um <iframe src> direto na rota). `inline`
 * pede ao backend o Content-Disposition inline (so PDF e imagem). Quem chama cria e revoga a URL do Blob.
 */
export const baixarAnexo = (processoId: string, anexoId: string, inline = true) =>
  api
    .get<Blob>(`${base(processoId)}/${encodeURIComponent(anexoId)}/download`, { params: { inline }, responseType: 'blob', silent: true, timeout: 60_000 })
    .then((r) => r.data)

export const formatarTamanho = (bytes: number) =>
  bytes < 1024 ? `${bytes} B` : bytes < 1024 * 1024 ? `${(bytes / 1024).toFixed(0)} KB` : `${(bytes / 1024 / 1024).toFixed(1)} MB`
