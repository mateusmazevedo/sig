import { api } from '@/services/api'
import type { CenarioSalvo, PremissasSimulador, SimuladorResultado } from '@/types/api'

/** Simulador de cenarios: "simular" so calcula (nada e gravado); so "salvar" grava, e apenas o cenario. */
export const ROTAS_SIMULADOR = {
  cenario: '/api/v1/simulador/cenario',
  cenarios: '/api/v1/simulador/cenarios',
} as const

export const simular = (premissas: Partial<PremissasSimulador>, sinal?: AbortSignal) =>
  api.post<SimuladorResultado>(ROTAS_SIMULADOR.cenario, premissas, { silent: true, signal: sinal }).then((r) => r.data)

export const salvarCenario = (nome: string, premissas: Partial<PremissasSimulador>) =>
  api.post<CenarioSalvo>(ROTAS_SIMULADOR.cenarios, { nome, premissas }).then((r) => r.data)

export const listarCenarios = () => api.get<CenarioSalvo[]>(ROTAS_SIMULADOR.cenarios, { silent: true }).then((r) => r.data)
