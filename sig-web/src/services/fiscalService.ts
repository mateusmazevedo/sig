import { api } from '@/services/api'
import type { ArrecadacaoResposta, DividaAtivaResposta, ExecucaoResposta, FolhaResposta } from '@/types/api'

/**
 * Modulos fiscais (somente leitura). `competencia` ("2026-11") e opcional: sem ela o backend devolve a mais recente
 * carregada. Fora de ROTAS_PAINEL de proposito: sao dados financeiros do municipio, nao entram no cache offline.
 * 404 = municipio ainda sem dados (a tela mostra o estado vazio).
 */
export const ROTAS_FISCAL = {
  arrecadacao: '/api/v1/fiscal/arrecadacao',
  dividaAtiva: '/api/v1/fiscal/divida-ativa',
  execucao: '/api/v1/fiscal/execucao-orcamentaria',
  folha: '/api/v1/fiscal/folha-de-pagamento',
} as const

const params = (competencia?: string) => (competencia ? { competencia } : undefined)

export const buscarArrecadacao = (competencia?: string) =>
  api.get<ArrecadacaoResposta>(ROTAS_FISCAL.arrecadacao, { params: params(competencia), silent: true }).then((r) => r.data)

export const buscarExecucao = (competencia?: string) =>
  api.get<ExecucaoResposta>(ROTAS_FISCAL.execucao, { params: params(competencia), silent: true }).then((r) => r.data)

export const buscarFolha = (competencia?: string) =>
  api.get<FolhaResposta>(ROTAS_FISCAL.folha, { params: params(competencia), silent: true }).then((r) => r.data)

export const buscarDividaAtiva = (competencia?: string) =>
  api.get<DividaAtivaResposta>(ROTAS_FISCAL.dividaAtiva, { params: params(competencia), silent: true }).then((r) => r.data)
