import { api } from '@/services/api'
import type { CargaImportacao, ModuloCarga, ResultadoImportacao, SecretariaItem } from '@/types/api'

export const ROTAS_IMPORTACAO = {
  carga: '/api/v1/importacao/carga',
  cargas: '/api/v1/importacao/cargas',
  secretarias: '/api/v1/secretarias',
} as const

/** Envia a planilha (.xlsx ou .csv). O municipio e a secretaria vem do token, nunca do formulario. */
export function enviarCarga(arquivo: File, modulo: ModuloCarga, competencia: string): Promise<ResultadoImportacao> {
  const corpo = new FormData()
  corpo.append('arquivo', arquivo)
  corpo.append('modulo', modulo)
  corpo.append('competencia', competencia)
  return api.post<ResultadoImportacao>(ROTAS_IMPORTACAO.carga, corpo, { silent: true, timeout: 120_000 }).then((r) => r.data)
}

export const buscarCargas = () =>
  api.get<CargaImportacao[]>(ROTAS_IMPORTACAO.cargas, { silent: true }).then((r) => r.data)

export const buscarSecretarias = () =>
  api.get<SecretariaItem[]>(ROTAS_IMPORTACAO.secretarias, { silent: true }).then((r) => r.data)
