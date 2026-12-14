import { api } from '@/services/api'
import type { AlertasAntiGaveta, AlertasVencimento, DashboardResumo, LrfResumo, ResumoAntiGaveta, TemaTenant } from '@/types/api'

/**
 * Rotas do "Painel de Bolso". Sao as UNICAS cacheadas pelo service worker (vite.config.ts) e as unicas
 * com ETag no backend (EtagConfig): mantenha as listas iguais.
 */
export const ROTAS_PAINEL = {
  alertas: '/api/v1/contratos/alertas',
  resumo: '/api/v1/dashboard/resumo',
  lrf: '/api/v1/executivo/lrf',
  tema: '/api/v1/tenant/tema',
  antiGavetaResumo: '/api/v1/escalonamento/resumo',
} as const

export const buscarAlertas = (silent = false) =>
  api.get<AlertasVencimento>(ROTAS_PAINEL.alertas, { silent }).then((r) => r.data)

/** Resumo consolidado do painel: risco de paralisacao (faixas separadas) e volume de despachos do mes. */
export const buscarDashboardResumo = (silent = false) =>
  api.get<DashboardResumo>(ROTAS_PAINEL.resumo, { silent }).then((r) => r.data)

/**
 * Cobrancas do Anti-Gaveta com nome de processo. Fora de ROTAS_PAINEL de proposito (LGPD): o dado e nominal,
 * entao nunca passa pelo cache do service worker.
 */
export const buscarAlertasAntiGaveta = (silent = false) =>
  api.get<AlertasAntiGaveta>('/api/v1/escalonamento/alertas', { silent }).then((r) => r.data)

/** So as contagens do Anti-Gaveta. Agregado: pode ficar no cache do service worker (ROTAS_PAINEL). */
export const buscarResumoAntiGaveta = (silent = false) =>
  api.get<ResumoAntiGaveta>(ROTAS_PAINEL.antiGavetaResumo, { silent }).then((r) => r.data)

export const buscarLrf = (silent = false) =>
  api.get<LrfResumo>(ROTAS_PAINEL.lrf, { silent }).then((r) => r.data)

/**
 * Tema do municipio. Com `dominio` e a rota PUBLICA da tela de login (sem token); sem ele, o do
 * municipio do usuario logado.
 */
export const buscarTema = (dominio?: string) =>
  api
    .get<TemaTenant>(ROTAS_PAINEL.tema, {
      params: dominio ? { dominio } : undefined,
      silent: true,
      publica: !!dominio,
    })
    .then((r) => r.data)

/** Termometro fiscal: tendencia da LRF e o que falta nos minimos. Dado financeiro do municipio: fora do cache offline. */
export const ROTA_PROJECAO_FISCAL = '/api/v1/executivo/projecao-fiscal'
export const buscarProjecaoFiscal = () =>
  api.get<import('@/types/api').ProjecaoFiscal>(ROTA_PROJECAO_FISCAL, { silent: true }).then((r) => r.data)

/** Radar de contratos: vencimentos, aditivos perto do limite e contratos sem fiscal. */
export const ROTA_RADAR_CONTRATOS = '/api/v1/contratos/radar'
export const buscarRadarContratos = () =>
  api.get<import('@/types/api').RadarContratos>(ROTA_RADAR_CONTRATOS, { silent: true }).then((r) => r.data)

/** Briefing Executivo do mes (PDF). */
export const ROTA_BRIEFING = '/api/v1/executivo/briefing/exportar'

export interface PontoLrf {
  competencia: string
  percentualPessoal: number | null
}

/** Historico mensal da LRF (ate 12 meses, mais antigo primeiro). Dado agregado do municipio. */
export const buscarHistoricoLrf = (silent = true) =>
  api.get<PontoLrf[]>('/api/v1/executivo/lrf/historico', { silent }).then((r) => r.data)
