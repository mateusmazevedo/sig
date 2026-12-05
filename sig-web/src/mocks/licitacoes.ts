import type { EtapaLicitacao, LicitacaoItem, LicitacoesPainel, SimuladorResultado, PremissasSimulador, NivelLrfApi, RiscoFiscal } from '@/types/api'
import { ETAPAS_ORDEM } from '@/utils/licitacao'

const ROTULOS: Record<EtapaLicitacao, [string, string, number, number | null]> = {
  DFD: ['DFD', 'Documento de formalização da demanda', 5, 4.2],
  ETP: ['ETP', 'Estudo técnico preliminar', 10, 9.1],
  TERMO_REFERENCIA: ['Termo de Referência', 'Termo de referência', 10, 8.4],
  PARECER_JURIDICO: ['Parecer Jurídico', 'Parecer jurídico', 7, 6.3],
  EDITAL: ['Edital', 'Publicação do edital', 8, 5.5],
  JULGAMENTO: ['Julgamento', 'Sessão pública e julgamento', 10, 7.8],
  HOMOLOGACAO: ['Homologação', 'Homologação e adjudicação', 5, 2.1],
}

const item = (n: number, objeto: string, etapa: EtapaLicitacao, dias: number, valor: number, modalidade = 'PREGAO', limite = 0): LicitacaoItem => {
  const [rotulo, , sla, media] = ROTULOS[etapa]
  const lim = limite || Math.ceil((media ?? sla) * 1.5)
  const travada = dias > lim
  return {
    id: `lic-${n}`, numero: `${String(n).padStart(3, '0')}/2026`, objeto, modalidade, etapa, etapaRotulo: rotulo, situacao: 'EM_ANDAMENTO',
    valorEstimado: valor, valorHomologado: null, secretariaId: null, secretariaNome: ['Saúde', 'Educação', 'Obras', 'Administração'][n % 4], processoId: null,
    contratoId: null, abertaEm: new Date().toISOString(), diasNaEtapa: dias, travada,
    mensagem: travada ? `Travado em ${rotulo} há ${dias} dias (o normal é até ${lim})` : `Em ${rotulo} há ${dias} ${dias === 1 ? 'dia' : 'dias'}`,
  }
}

export function licitacoesDemo(): LicitacoesPainel {
  const itens: LicitacaoItem[] = [
    item(1, 'Aquisição de medicamentos básicos', 'PARECER_JURIDICO', 21, 1_800_000),
    item(2, 'Reforma da UBS Centro', 'PARECER_JURIDICO', 4, 950_000, 'CONCORRENCIA'),
    item(3, 'Merenda escolar — 2º semestre', 'EDITAL', 3, 2_400_000),
    item(4, 'Pavimentação do bairro Vila Nova', 'JULGAMENTO', 6, 5_200_000, 'CONCORRENCIA'),
    item(5, 'Locação de veículos', 'ETP', 18, 640_000),
    item(6, 'Material de expediente', 'DFD', 1, 120_000, 'DISPENSA'),
    item(7, 'Sistema de gestão escolar', 'TERMO_REFERENCIA', 7, 380_000),
    item(8, 'Ambulância tipo B', 'HOMOLOGACAO', 2, 410_000),
  ]
  itens.push({ ...item(9, 'Combustíveis', 'HOMOLOGACAO', 0, 1_100_000), situacao: 'CONCLUIDA', valorHomologado: 1_020_000, travada: false, diasNaEtapa: null, mensagem: 'Concluída' })
  const andamento = itens.filter((i) => i.situacao === 'EM_ANDAMENTO')
  const etapas = ETAPAS_ORDEM.map((e) => {
    const [rotulo, descricao, sla, media] = ROTULOS[e]
    const doGrupo = andamento.filter((i) => i.etapa === e)
    return { etapa: e, rotulo, descricao, emAndamento: doGrupo.length, travadas: doGrupo.filter((i) => i.travada).length,
      tempoMedioDias: media, amostras: 6, limiteDias: media ? Math.ceil(media * 1.5) : sla }
  })
  const travadas = andamento.filter((i) => i.travada)
  return {
    referencia: new Date().toISOString().slice(0, 10),
    resumo: { emAndamento: andamento.length, concluidas: 1, travadas: travadas.length,
      valorEmAndamento: andamento.reduce((t, i) => t + i.valorEstimado, 0), cicloMedioDias: 47.3 },
    etapas,
    gargalos: [
      '1 compra travada em Parecer Jurídico (a pior há 21 dias)',
      '1 compra travada em ETP (a pior há 18 dias)',
    ],
    itens: itens.sort((a, b) => Number(b.travada) - Number(a.travada)),
    truncado: false,
  }
}

// ---------------------------------------------------------------- simulador (porta simplificada do backend)
const RCL = 100_000_000
const DESPESA = 50_000_000
const LIMITE = 54
const ALERTA = 48.6
const PRUDENCIAL = 51.3
const nivel = (p: number): NivelLrfApi => (p > LIMITE ? 'EXCEDIDO' : p > PRUDENCIAL ? 'PRUDENCIAL' : p > ALERTA ? 'ALERTA' : 'OK')
const r2 = (n: number) => Math.round(n * 100) / 100

export function simuladorDemo(entrada: Partial<PremissasSimulador>): SimuladorResultado {
  const p: PremissasSimulador = { reajusteSalarialPct: 0, novosServidores: 0, salarioMedioNovos: 0, quedaArrecadacaoPct: 0, mesesDeEfeito: 12, horizonteMeses: 12, ...entrada }
  const impactoReajuste = (DESPESA * p.reajusteSalarialPct * p.mesesDeEfeito) / 1200
  const custoNovos = p.novosServidores * p.salarioMedioNovos * 1.22 * p.mesesDeEfeito
  const despesa = DESPESA + impactoReajuste + custoNovos
  const rcl = RCL * (1 - p.quedaArrecadacaoPct / 100)
  const pct = (despesa / rcl) * 100
  const nv = nivel(pct)
  const risco: RiscoFiscal = nv === 'EXCEDIDO' ? 'CRITICO' : nv === 'OK' ? 'SEGURO' : 'ATENCAO'
  const aplicado = (22 * RCL) / rcl
  const perda = (10_000_000 * p.quedaArrecadacaoPct) / 100
  const impacto = perda + custoNovos / p.mesesDeEfeito + (impactoReajuste / p.mesesDeEfeito)
  const serie = Array.from({ length: p.horizonteMeses }, (_, i) => ({ mes: i + 1, base: 18_000_000, cenario: 18_000_000 - impacto * (i + 1) }))
  const ruptura = serie.find((s) => s.cenario < 0)?.mes ?? null
  const riscoCaixa: RiscoFiscal = ruptura ? 'CRITICO' : impacto > 0 ? 'ATENCAO' : 'SEGURO'
  return {
    simulado: true, geradoEm: new Date().toISOString(), premissas: p, competenciaLrf: '2026-11-01',
    pessoal: {
      percentualBase: 50, nivelBase: 'ALERTA', percentualCenario: r2(pct), nivelCenario: nv, variacaoPp: r2(pct - 50), limitePct: LIMITE,
      alertaPct: ALERTA, prudencialPct: PRUDENCIAL, despesaBase: DESPESA, despesaCenario: despesa, rclBase: RCL, rclCenario: rcl,
      impactoReajuste, custoNovosServidores: custoNovos, folgaBase: 2_000_000, folgaCenario: r2((LIMITE / 100) * rcl - despesa),
      reajusteMaximoPrudencialPct: 2.6, reajusteMaximoLegalPct: 8, risco,
      mensagem: nv === 'EXCEDIDO' ? `Despesa de pessoal em ${r2(pct)}% da RCL: acima do limite legal de ${LIMITE}%.` : `Despesa de pessoal em ${r2(pct)}% da RCL.`,
    },
    minimos: [{ area: 'Ensino', aplicadoAntesPct: 22, aplicadoDepoisPct: r2(aplicado), piorou: false,
      depois: { area: 'Ensino', fundamento: 'CF, art. 212', minimoPct: 25, aplicadoPct: r2(aplicado), faltaPp: r2(25 - aplicado), valorAAplicar: null, valorPorMes: null,
        mesesRestantes: 1, situacao: aplicado >= 25 ? 'CUMPRIDO' : 'A_CUMPRIR', risco: aplicado >= 25 ? 'SEGURO' : 'CRITICO',
        mensagem: aplicado >= 25 ? 'Mínimo cumprido' : `Faltam ${r2(25 - aplicado)} p.p. para o mínimo` } }],
    baseDosMinimosEstimada: true,
    caixa: { disponibilidadeAtual: 18_000_000, perdaReceitaMensal: perda, custoAdicionalMensal: impacto - perda, impactoMensal: impacto, serie,
      mesDeRuptura: ruptura, risco: riscoCaixa,
      mensagem: ruptura ? `O caixa fica negativo no mês ${ruptura}.` : 'O caixa se mantém positivo no horizonte.' },
    veredito: risco,
    alertas: nv === 'EXCEDIDO' ? ['Despesa de pessoal acima do limite legal da LRF.'] : [],
    pressupostos: ['Simulação em memória: nenhum dado real do município é alterado. (demonstração)'],
  }
}
