import { api } from '@/services/api'
import type { EventoAuditoria, LinhaDoTempoResposta, Pagina, ProcessoResumo } from '@/types/api'

export const buscarLinhaDoTempo = (id: string) =>
  api.get<LinhaDoTempoResposta>(`/api/v1/processos/${encodeURIComponent(id)}/linha-do-tempo`).then((r) => r.data)

export interface FiltroProcessos {
  tipo?: string
  status?: string
  pagina?: number
  tamanho?: number
}

/**
 * Painel de processos (base 0). Vem do mais urgente para o menos urgente: o backend ordena pelo prazo final
 * e deixa para o fim os processos sem prazo. O RLS restringe ao municipio do token.
 */
export const listarProcessos = (f: FiltroProcessos = {}, silent = false) =>
  api
    .get<Pagina<ProcessoResumo>>('/api/v1/processos', {
      params: { tipo: f.tipo || undefined, status: f.status || undefined, page: f.pagina ?? 0, size: f.tamanho ?? 20 },
      silent,
    })
    .then((r) => r.data)

/** Executa uma acao do fluxo (ENVIAR, EMITIR_PARECER...). Transicao inexistente = 422; sem o papel = 403. */
export const tramitar = (id: string, acao: string, motivo?: string) =>
  api
    .post<ProcessoResumo>(`/api/v1/processos/${encodeURIComponent(id)}/tramitar`, { acao, motivo: motivo ?? null })
    .then((r) => r.data)

/** Trilha de auditoria do processo (cronologia inalteravel). */
export const buscarAuditoria = (id: string) =>
  api.get<EventoAuditoria[]>(`/api/v1/processos/${encodeURIComponent(id)}/auditoria`, { silent: true }).then((r) => r.data)

/** Mesas para onde o processo pode ser encaminhado (previstas no fluxo do tipo). */
export const buscarMesasDestino = (id: string) =>
  api.get<string[]>(`/api/v1/processos/${encodeURIComponent(id)}/mesas-destino`, { silent: true }).then((r) => r.data)

/** Encaminha a outra mesa, sem mudar o status. Devolver = encaminhar de volta a mesa anterior. */
export const encaminharMesa = (id: string, mesaDestino: string, prazoDias: number | null, motivo: string) =>
  api
    .post<ProcessoResumo>(`/api/v1/processos/${encodeURIComponent(id)}/encaminhar`, { mesaDestino, prazoDias, motivo })
    .then((r) => r.data)

export interface AnotacaoProcesso {
  id: string
  autorEmail: string
  texto: string
  criadoEm: string
}
export interface ItemAlertaPrazo {
  id: string
  numero: string
  assunto: string
  statusAtual: string
  prazoFinal: string
  vencido: boolean
}
export interface GrupoAlertaPrazo {
  mesa: string
  total: number
  vencidos: number
  processos: ItemAlertaPrazo[]
}

export const estaAcompanhando = (id: string) =>
  api.get<{ acompanhando: boolean }>(`/api/v1/processos/${encodeURIComponent(id)}/acompanhamento`, { silent: true }).then((r) => r.data.acompanhando)

export const definirAcompanhamento = (id: string, ligar: boolean) =>
  (ligar
    ? api.post(`/api/v1/processos/${encodeURIComponent(id)}/acompanhar`)
    : api.delete(`/api/v1/processos/${encodeURIComponent(id)}/acompanhar`)
  ).then((r) => r.data as { acompanhando: boolean })

export const listarAnotacoes = (id: string) =>
  api.get<AnotacaoProcesso[]>(`/api/v1/processos/${encodeURIComponent(id)}/anotacoes`, { silent: true }).then((r) => r.data)

export const anotarProcesso = (id: string, texto: string) =>
  api.post<AnotacaoProcesso>(`/api/v1/processos/${encodeURIComponent(id)}/anotacoes`, { texto }).then((r) => r.data)

/** Alertas de prazo por mesa: vencidos e os que vencem em ate `dias`. */
export const buscarAlertasPrazo = (dias = 3) =>
  api.get<GrupoAlertaPrazo[]>('/api/v1/processos/alertas-prazo', { params: { dias }, silent: true }).then((r) => r.data)
