import type { NivelLrfApi, PremissasSimulador, RiscoFiscal } from '@/types/api'
import type { NivelLrf } from '@/utils/lrf'

export const PREMISSAS_ZERADAS: PremissasSimulador = {
  reajusteSalarialPct: 0,
  novosServidores: 0,
  salarioMedioNovos: 0,
  quedaArrecadacaoPct: 0,
  mesesDeEfeito: 12,
  horizonteMeses: 12,
}

/** O backend nomeia o nivel em maiusculas; o termometro usa minusculas. */
export const nivelDoTermometro = (n: NivelLrfApi): NivelLrf => n.toLowerCase() as NivelLrf

/** Tem alguma premissa diferente do zero (so entao ha o que comparar com a base). */
export const temPremissa = (p: PremissasSimulador) =>
  p.reajusteSalarialPct !== 0 || p.novosServidores > 0 || p.quedaArrecadacaoPct > 0

/** Corpo enviado ao backend: numeros validos e dentro das faixas que ele aceita (evita 400 enquanto o usuario digita). */
export function normalizarPremissas(p: PremissasSimulador): PremissasSimulador {
  const num = (v: unknown) => (Number.isFinite(Number(v)) ? Number(v) : 0)
  const faixa = (v: unknown, min: number, max: number) => Math.min(max, Math.max(min, num(v)))
  return {
    reajusteSalarialPct: faixa(p.reajusteSalarialPct, -30, 100),
    novosServidores: Math.round(faixa(p.novosServidores, 0, 100000)),
    salarioMedioNovos: faixa(p.salarioMedioNovos, 0, 1000000),
    quedaArrecadacaoPct: faixa(p.quedaArrecadacaoPct, 0, 90),
    mesesDeEfeito: Math.round(faixa(p.mesesDeEfeito, 1, 12)),
    horizonteMeses: Math.round(faixa(p.horizonteMeses, 1, 24)),
  }
}

export const ROTULO_VEREDITO: Record<RiscoFiscal, { rotulo: string; badge: string }> = {
  SEGURO: { rotulo: 'Cenário seguro', badge: 'badge-sucesso' },
  ATENCAO: { rotulo: 'Exige atenção', badge: 'badge-alerta' },
  CRITICO: { rotulo: 'Cenário crítico', badge: 'badge-critico' },
}

/** Atalhos de cenario para o gestor nao partir do zero. */
export const CENARIOS_PRONTOS: { nome: string; premissas: Partial<PremissasSimulador> }[] = [
  { nome: 'Reajuste de 5% na folha', premissas: { reajusteSalarialPct: 5 } },
  { nome: '100 novos servidores (R$ 3.000)', premissas: { novosServidores: 100, salarioMedioNovos: 3000 } },
  { nome: 'Queda de 10% na arrecadação', premissas: { quedaArrecadacaoPct: 10 } },
]
