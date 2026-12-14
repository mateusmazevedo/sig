import { api } from '@/services/api'

export interface ResultadoBusca {
  tipo: 'PROCESSO' | 'CONTRATO' | 'LICITACAO'
  titulo: string
  subtitulo: string
  rota: string
}

/** Busca unica (processos, contratos, licitacoes). Termo curto e recusado pelo backend (422). */
export const buscarGlobal = (q: string) =>
  api.get<ResultadoBusca[]>('/api/v1/busca', { params: { q }, silent: true }).then((r) => r.data)

export const ROTULO_TIPO_BUSCA: Record<ResultadoBusca['tipo'], string> = {
  PROCESSO: 'Processo',
  CONTRATO: 'Contrato',
  LICITACAO: 'Licitação',
}
