/**
 * Respostas DE DEMONSTRACAO dos modulos fiscais para o backend de mentira (npm run dev:mock). A aplicacao de verdade
 * le /api/v1/fiscal/... (fiscalService.ts); este arquivo so e importado por mocks/index.ts e nao entra no build normal.
 * Mesma forma das respostas do FiscalController. Valores ficticios, em reais.
 */
import type {
  ArrecadacaoResposta, DividaAtivaResposta, DividaCelula, DividaFatia, ExecucaoResposta, ExecucaoSecretaria, FolhaResposta, FolhaSecretaria, FolhaVinculo,
  MinimoConstitucional, ReceitaPorFonte, SaldoCaixa,
} from '@/types/api'

const COMPETENCIA = '2026-11-01'

// ---- Arrecadacao & Caixa --------------------------------------------------------------------
const RECEITAS: ReceitaPorFonte[] = [
  { fonte: 'ICMS (cota-parte)', previsaoAnual: 210_000_000, metaMes: 17_500_000, arrecadadoMes: 17_620_000, acumulado: 189_540_000, acumuladoAnoAnterior: 176_910_000 },
  { fonte: 'FUNDEB', previsaoAnual: 175_000_000, metaMes: 14_580_000, arrecadadoMes: 15_040_000, acumulado: 158_310_000, acumuladoAnoAnterior: 149_820_000 },
  { fonte: 'ISS', previsaoAnual: 142_000_000, metaMes: 11_830_000, arrecadadoMes: 12_910_000, acumulado: 128_420_000, acumuladoAnoAnterior: 119_640_000 },
  { fonte: 'FPM', previsaoAnual: 96_000_000, metaMes: 8_000_000, arrecadadoMes: 8_410_000, acumulado: 86_930_000, acumuladoAnoAnterior: 82_240_000 },
  { fonte: 'Transferências do SUS', previsaoAnual: 88_000_000, metaMes: 7_330_000, arrecadadoMes: 7_190_000, acumulado: 79_120_000, acumuladoAnoAnterior: 74_010_000 },
  { fonte: 'IPTU', previsaoAnual: 38_500_000, metaMes: 3_210_000, arrecadadoMes: 1_940_000, acumulado: 36_230_000, acumuladoAnoAnterior: 33_080_000 },
  { fonte: 'ITBI', previsaoAnual: 21_000_000, metaMes: 1_750_000, arrecadadoMes: 1_680_000, acumulado: 18_310_000, acumuladoAnoAnterior: 19_540_000 },
  { fonte: 'Demais receitas', previsaoAnual: 31_500_000, metaMes: 2_630_000, arrecadadoMes: 2_420_000, acumulado: 27_240_000, acumuladoAnoAnterior: 26_070_000 },
]

const CAIXA: SaldoCaixa[] = [
  { origem: 'Recursos ordinários (livres)', vinculado: false, saldo: 61_420_000 },
  { origem: 'Educação (MDE e FUNDEB)', vinculado: true, saldo: 31_480_000 },
  { origem: 'Saúde (ASPS e SUS)', vinculado: true, saldo: 22_790_000 },
  { origem: 'Convênios e transferências voluntárias', vinculado: true, saldo: 9_660_000 },
]

/** Compromissos ja assumidos que o caixa precisa cobrir (restos a pagar e despesas liquidadas a pagar). */
const OBRIGACOES_A_PAGAR = 38_250_000

// ---- Execucao orcamentaria ------------------------------------------------------------------
const EXECUCAO: ExecucaoSecretaria[] = [
  { secretaria: 'Educação', dotacaoAtualizada: 198_400_000, empenhado: 183_900_000, liquidado: 171_200_000, pago: 168_300_000 },
  { secretaria: 'Saúde', dotacaoAtualizada: 176_800_000, empenhado: 164_100_000, liquidado: 152_700_000, pago: 148_900_000 },
  { secretaria: 'Infraestrutura e Obras', dotacaoAtualizada: 94_600_000, empenhado: 71_300_000, liquidado: 58_900_000, pago: 52_400_000 },
  { secretaria: 'Administração e Finanças', dotacaoAtualizada: 61_200_000, empenhado: 57_800_000, liquidado: 55_100_000, pago: 54_600_000 },
  { secretaria: 'Assistência Social', dotacaoAtualizada: 38_900_000, empenhado: 33_400_000, liquidado: 31_000_000, pago: 30_200_000 },
  { secretaria: 'Segurança e Trânsito', dotacaoAtualizada: 27_300_000, empenhado: 22_900_000, liquidado: 20_800_000, pago: 20_100_000 },
  { secretaria: 'Cultura, Esporte e Turismo', dotacaoAtualizada: 18_700_000, empenhado: 11_200_000, liquidado: 8_400_000, pago: 7_300_000 },
]

const MINIMOS: MinimoConstitucional[] = [
  { area: 'Manutenção e desenvolvimento do ensino', fundamento: 'CF, art. 212', minimoPct: 25, aplicadoPct: 27.4 },
  { area: 'Ações e serviços públicos de saúde', fundamento: 'LC 141/2012, art. 7º', minimoPct: 15, aplicadoPct: 16.1 },
]

// ---- Folha de pagamento ---------------------------------------------------------------------
const FOLHA: FolhaSecretaria[] = [
  { secretaria: 'Educação', servidores: 6_214, bruto: 14_820_000, encargos: 3_260_000, liquido: 11_540_000, brutoMesAnterior: 14_760_000 },
  { secretaria: 'Saúde', servidores: 4_388, bruto: 11_930_000, encargos: 2_630_000, liquido: 9_310_000, brutoMesAnterior: 11_410_000 },
  { secretaria: 'Infraestrutura e Obras', servidores: 1_452, bruto: 3_070_000, encargos: 675_000, liquido: 2_410_000, brutoMesAnterior: 3_090_000 },
  { secretaria: 'Administração e Finanças', servidores: 1_187, bruto: 3_540_000, encargos: 780_000, liquido: 2_760_000, brutoMesAnterior: 3_520_000 },
  { secretaria: 'Assistência Social', servidores: 902, bruto: 1_980_000, encargos: 436_000, liquido: 1_550_000, brutoMesAnterior: 1_970_000 },
  { secretaria: 'Segurança e Trânsito', servidores: 733, bruto: 1_860_000, encargos: 409_000, liquido: 1_460_000, brutoMesAnterior: 1_850_000 },
  { secretaria: 'Cultura, Esporte e Turismo', servidores: 318, bruto: 690_000, encargos: 152_000, liquido: 540_000, brutoMesAnterior: 700_000 },
]

const VINCULOS: FolhaVinculo[] = [
  { vinculo: 'Efetivos', servidores: 9_870, bruto: 22_110_000 },
  { vinculo: 'Comissionados', servidores: 1_340, bruto: 4_920_000 },
  { vinculo: 'Contratados (temporários)', servidores: 2_129, bruto: 5_460_000 },
  { vinculo: 'Aposentados e pensionistas', servidores: 1_855, bruto: 5_400_000 },
]

const PESSOAL = { competenciaLrf: COMPETENCIA, percentual: 47.8, limitePct: 54, alertaPct: 48.6, prudencialPct: 51.3 }

/** Lancado do mes (so IPTU, ISS e ITBI informam): com o arrecadado fecha o "lancado vs. arrecadado". */
const LANCADO: Record<string, number> = { IPTU: 4_330_000, ISS: 13_250_000, ITBI: 1_880_000 }
const inadimplencia = (lancado: number, arrecadado: number) => Math.round((Math.max(lancado - arrecadado, 0) / lancado) * 1000) / 10

export const fiscalArrecadacaoDemo = (): ArrecadacaoResposta => {
  const receitas = RECEITAS.map((r) => {
    const l = LANCADO[r.fonte]
    return l ? { ...r, lancadoMes: l, inadimplenciaPct: inadimplencia(l, r.arrecadadoMes) } : { ...r, lancadoMes: null, inadimplenciaPct: null }
  })
  const com = receitas.filter((r) => r.lancadoMes)
  const lancado = com.reduce((t, r) => t + (r.lancadoMes ?? 0), 0)
  const arrecadado = com.reduce((t, r) => t + r.arrecadadoMes, 0)
  return {
    competencia: COMPETENCIA, receitas, caixa: CAIXA, obrigacoesAPagar: OBRIGACOES_A_PAGAR,
    lancadoVsArrecadado: { lancado, arrecadado, naoArrecadado: Math.max(lancado - arrecadado, 0), inadimplenciaPct: inadimplencia(lancado, arrecadado) },
  }
}

// ---- Divida ativa (agregada: tributo x faixa x bairro) -----------------------------------------
const FAIXAS_DEMO = [['ATE_90_DIAS', 0.3, 0.06], ['91_A_180_DIAS', 0.24, 0.045], ['181_A_365_DIAS', 0.25, 0.03], ['ACIMA_365_DIAS', 0.21, 0.012]] as const
const TRIBUTOS_DEMO = [['IPTU', 52_000_000, 2400], ['ISS', 21_000_000, 9800], ['TAXAS', 6_500_000, 700], ['ITBI', 3_000_000, 6500]] as const
const BAIRROS_DEMO = [['Centro', 0.34], ['Jardim das Palmeiras', 0.22], ['Vila Nova', 0.17], ['Distrito Industrial', 0.15], ['Zona Rural', 0.12]] as const

export const fiscalDividaAtivaDemo = (): DividaAtivaResposta => {
  const celulas: DividaCelula[] = []
  const bairros = new Map<string, DividaFatia>()
  const faixas = new Map<string, DividaFatia>()
  const tributos = new Map<string, DividaFatia>()
  let saldoTotal = 0
  let recTotal = 0
  let inscTotal = 0
  const somar = (m: Map<string, DividaFatia>, chave: string, insc: number, saldo: number, rec: number) => {
    const a = m.get(chave) ?? { chave, inscricoes: 0, saldoAberto: 0, recuperado: 0, participacaoPct: 0, recuperacaoPct: 0 }
    a.inscricoes += insc; a.saldoAberto += saldo; a.recuperado += rec
    m.set(chave, a)
  }
  for (const [tributo, base, ticket] of TRIBUTOS_DEMO) {
    for (const [faixa, pf, rf] of FAIXAS_DEMO) {
      let saldoCelula = 0
      for (const [bairro, pb] of BAIRROS_DEMO) {
        const saldo = Math.round((base * pf * pb) / 100) * 100
        const rec = Math.round((saldo * rf) / 100) * 100
        const insc = Math.max(1, Math.round(saldo / ticket))
        somar(bairros, bairro, insc, saldo, rec); somar(faixas, faixa, insc, saldo, rec); somar(tributos, tributo, insc, saldo, rec)
        saldoCelula += saldo; saldoTotal += saldo; recTotal += rec; inscTotal += insc
      }
      celulas.push({ tributo, faixa, saldoAberto: saldoCelula })
    }
  }
  const taxa = (s: number, r: number) => (s + r > 0 ? Math.round((r / (s + r)) * 1000) / 10 : 0)
  const fecha = (m: Map<string, DividaFatia>, ordem?: readonly string[]) =>
    [...m.values()]
      .map((f) => ({ ...f, participacaoPct: Math.round((f.saldoAberto / saldoTotal) * 1000) / 10, recuperacaoPct: taxa(f.saldoAberto, f.recuperado) }))
      .sort((a, b) => (ordem ? ordem.indexOf(a.chave) - ordem.indexOf(b.chave) : b.saldoAberto - a.saldoAberto))
  const porBairro = fecha(bairros)
  const porFaixa = fecha(faixas, FAIXAS_DEMO.map((f) => f[0]))
  return {
    competencia: COMPETENCIA, inscricoes: inscTotal, saldoAberto: saldoTotal, recuperado: recTotal,
    taxaRecuperacaoPct: taxa(saldoTotal, recTotal),
    concentracaoTop3Pct: Math.round(porBairro.slice(0, 3).reduce((t, b) => t + b.participacaoPct, 0) * 10) / 10,
    acima365Pct: porFaixa.find((f) => f.chave === 'ACIMA_365_DIAS')?.participacaoPct ?? 0,
    porTributo: fecha(tributos), porFaixa, porBairro, matriz: celulas,
  }
}
export const fiscalExecucaoDemo = (): ExecucaoResposta => ({ competencia: COMPETENCIA, secretarias: EXECUCAO, minimos: MINIMOS })
export const fiscalFolhaDemo = (): FolhaResposta => ({
  competencia: COMPETENCIA, secretarias: FOLHA, vinculos: VINCULOS, pessoal: PESSOAL,
})
