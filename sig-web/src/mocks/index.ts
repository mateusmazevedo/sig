import { AxiosError, type AxiosAdapter, type AxiosResponse, type InternalAxiosRequestConfig } from 'axios'
import { api } from '@/services/api'
import { ROTAS_FISCAL } from '@/services/fiscalService'
import { ROTAS_IMPORTACAO } from '@/services/importacaoService'
import { ROTA_LICITACOES } from '@/services/licitacaoService'
import { ROTAS_SIMULADOR } from '@/services/simuladorService'
import { licitacoesDemo, simuladorDemo } from '@/mocks/licitacoes'
import { ROTA_PROJECAO_FISCAL, ROTA_RADAR_CONTRATOS } from '@/services/painelService'
import { ROTAS_PAINEL } from '@/services/painelService'
import { fiscalArrecadacaoDemo, fiscalDividaAtivaDemo, fiscalExecucaoDemo, fiscalFolhaDemo } from '@/mocks/fiscal'
import type {
  AditivoItem, ComprovanteItem, ContratoItem, FilaDespacho, LiberacaoPagamento, ProcessoResumo,
  AlertasAntiGaveta, AlertasVencimento, LinhaDoTempoResposta, LoginResposta, LrfResumo, NivelAlertaAditivo, Pagina, Papel, PerfilOpcao,
  StatusAditivo, StatusContrato, TemaTenant, TipoAditivo, TipoComprovante, UsuarioItem,
} from '@/types/api'
import { PERFIL_INFO, ORDEM_PERFIS } from '@/utils/perfis'

/**
 * Backend de mentira, so para desenvolver a interface (npm run dev:mock). Nao ha sessao pronta: a tela
 * de login funciona de verdade. Municipios: "rosario" (verde-azulado) e "saoluis" (roxo).
 *
 * Entrar:  qualquer e-mail  +  senha "demo1234"   (senha "bloqueio" simula conta bloqueada)
 *   Papel pelo inicio do e-mail: "fiscal..." => FISCAL, "gestor..." => GESTOR_CONTRATO; demais => PREFEITO
 * Gestao de acessos (/acessos): usuarios em memoria, com paginacao, busca, filtro, criar, ativar/inativar e redefinir.
 *   /acessos?vazio=1  lista vazia   |   e-mail "repetido@x.gov.br" no cadastro => 409
 * Velocimetro:  /?lrf=47 (verde)  ?lrf=50 (amarelo)  ?lrf=52.4 (prudencial)  ?lrf=55.2 (vermelho)
 * Outro municipio no login (so em dev):  /login?dominio=saoluis   |   desconhecido:  ?dominio=xyz
 */
const b64 = (o: object) => btoa(JSON.stringify(o)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')

const TENANT = 'a0000000-0000-4000-8000-000000000001'
const EU = 'demo'

function criarToken(email: string, perfis: Papel[]): LoginResposta {
  const exp = Math.floor(Date.now() / 1000) + 4 * 3600
  const nome = email.split('@')[0]!.replace(/[._]/g, ' ').replace(/\b\w/g, (c) => c.toUpperCase())
  const token = `${b64({ alg: 'none' })}.${b64({ sub: EU, exp, name: nome, email, tenant_id: TENANT, roles: perfis })}.demo`
  return {
    accessToken: token,
    tokenType: 'Bearer',
    expiraEm: new Date(exp * 1000).toISOString(),
    usuario: { id: EU, tenantId: TENANT, nome, email, perfis },
  }
}

// ------------------------------------------------------------------ painel

const RCL = 182_400_000

function lrf(): LrfResumo {
  const pedido = Number(new URLSearchParams(window.location.search).get('lrf'))
  const percentual = Number.isFinite(pedido) && pedido > 0 ? pedido : 52.4
  const despesa = Math.round((RCL * percentual) / 100)
  return {
    competencia: '2026-10-01',
    percentualPessoal: percentual,
    limitePct: 54,
    alertaPct: 90,
    prudencialPct: 95,
    rcl12m: RCL,
    despesaPessoal12m: despesa,
    folgaReais: Math.round((RCL * 54) / 100) - despesa,
  }
}

/** Termometro fiscal de demonstracao: acompanha ?lrf= do painel para exercitar os tres riscos. */
function projecaoFiscalDemo(): import('@/types/api').ProjecaoFiscal {
  const p = lrf().percentualPessoal
  const nivel = p > 54 ? 'EXCEDIDO' : p > 51.3 ? 'PRUDENCIAL' : p > 48.6 ? 'ALERTA' : 'OK'
  const meses = nivel === 'OK' || nivel === 'ALERTA' ? Math.max(1, Math.ceil((51.3 - p) / 0.4)) : 0
  const risco = nivel === 'OK' && meses > 12 ? 'SEGURO' : nivel === 'OK' || nivel === 'ALERTA' ? (meses <= 6 ? 'CRITICO' : 'ATENCAO') : 'CRITICO'
  const mensagem =
    nivel === 'EXCEDIDO' ? `Limite legal de 54,0% excedido (${p}%). Aplicam-se as vedações do art. 22 da LRF.`
    : nivel === 'PRUDENCIAL' ? `Acima do limite prudencial (51,3%), em ${p}%. Projeção de rompimento do limite legal de 54,0% em ${Math.ceil((54 - p) / 0.4)} meses (mai/2027), no ritmo atual de +0,40 p.p. ao mês.`
    : risco === 'SEGURO' ? `Dentro do limite (${p}%). Sem rompimento do limite prudencial projetado nos próximos 24 meses.`
    : `Projeção de rompimento do limite prudencial (51,3%) em ${meses} ${meses === 1 ? 'mês' : 'meses'}, no ritmo atual de +0,40 p.p. ao mês.`
  return {
    referencia: '2026-12-03',
    baseEstimada: true,
    pessoal: {
      competencia: '2026-10-01', percentualAtual: p, tendenciaPpMes: 0.4, mesesAnalisados: 6, nivelAtual: nivel,
      prudencial: { limiarPct: 51.3, meses: nivel === 'PRUDENCIAL' || nivel === 'EXCEDIDO' ? 0 : meses, previsto: null },
      legal: { limiarPct: 54, meses: nivel === 'EXCEDIDO' ? 0 : Math.ceil((54 - p) / 0.4), previsto: null },
      percentualEm6Meses: Math.round((p + 2.4) * 100) / 100, risco, mensagem,
    },
    minimos: [
      { area: 'Educação', fundamento: 'CF, art. 212', minimoPct: 25, aplicadoPct: 21.2, faltaPp: 3.8, valorAAplicar: 4_180_000, valorPorMes: 2_090_000, mesesRestantes: 2, situacao: 'A_CUMPRIR', risco: 'CRITICO',
        mensagem: 'Educação: faltam R$ 4,2 mi (3,8% da base) para o mínimo de 25,0% até dez/2026 (R$ 2,1 mi por mês, 2 meses restantes).' },
      { area: 'Saúde', fundamento: 'LC 141/2012, art. 7º', minimoPct: 15, aplicadoPct: 15.4, faltaPp: 0, valorAAplicar: 0, valorPorMes: 0, mesesRestantes: 2, situacao: 'MARGEM_CURTA', risco: 'ATENCAO',
        mensagem: 'Saúde: mínimo de 15,0% cumprido, mas com folga de apenas 0,4%. Acompanhe até dez/2026.' },
    ],
  }
}

/** Radar de contratos de demonstracao (o primeiro tem processo aberto, que o Modo Despacho acha na fila). */
function radarContratosDemo(): import('@/types/api').RadarContratos {
  const itens: import('@/types/api').RadarItem[] = [
    { id: 'ctr-0412', numero: '0412', ano: 2026, objeto: 'Manutenção e recapeamento de vias urbanas', secretariaNome: 'Secretaria de Obras e Mobilidade', fornecedor: 'Construtora Vale Norte Ltda',
      valorAtual: 2_480_000, vigenciaFim: dataDeDemo(12), diasParaVencer: 12, faixa: 'ATE_30', nivelAditivo: 'CRITICO', usoLimiteAditivoPct: 92, limiteAcrescimoPct: 25, semFiscal: false, prioridade: 'CRITICA',
      motivos: ['Vence em 12 dias', 'Aditivos em 92% do limite legal de 25%'], processoId: 'demo-verde' },
    { id: 'ctr-0398', numero: '0398', ano: 2026, objeto: 'Coleta e transporte de resíduos sólidos', secretariaNome: 'Secretaria de Meio Ambiente', fornecedor: 'Ecoserv Coleta S/A',
      valorAtual: 1_920_000, vigenciaFim: dataDeDemo(27), diasParaVencer: 27, faixa: 'ATE_30', nivelAditivo: 'NORMAL', usoLimiteAditivoPct: 74, limiteAcrescimoPct: 25, semFiscal: true, prioridade: 'CRITICA',
      motivos: ['Vence em 27 dias', 'Sem fiscal designado'], processoId: null },
    { id: 'ctr-0433', numero: '0433', ano: 2026, objeto: 'Serviços de limpeza predial', secretariaNome: 'Secretaria de Administração', fornecedor: 'Limpa Forte Serviços Ltda',
      valorAtual: 610_000, vigenciaFim: dataDeDemo(75), diasParaVencer: 75, faixa: 'ATE_90', nivelAditivo: 'NORMAL', usoLimiteAditivoPct: 10, limiteAcrescimoPct: 25, semFiscal: false, prioridade: 'MEDIA',
      motivos: ['Vence em 75 dias'], processoId: null },
  ]
  return {
    referencia: '2026-12-03', itens, truncado: false,
    resumo: { vencidos: 0, ate30Dias: 2, ate60Dias: 2, ate90Dias: 3, aditivosNoLimite: 1, semFiscal: 1, total: 3 },
  }
}

const alertas: AlertasVencimento = {
  referencia: '2026-12-03',
  ate30Dias: 2,
  ate60Dias: 5,
  ate90Dias: 9,
  vencidosSemEncerramento: 1,
}

const TEMAS: Record<string, TemaTenant> = {
  rosario: { nome: 'Prefeitura de Rosário', brasaoUrl: null, cores: { primaria: '#0f766e', secundaria: '#b45309' } },
  saoluis: { nome: 'Prefeitura de São Luís', brasaoUrl: null, cores: { primaria: '#6d28d9', secundaria: '#db2777' } },
}

// ------------------------------------------------------------------ usuarios (em memoria)

const minutos = (n: number) => new Date(Date.now() - n * 60_000).toISOString()

function novoUsuario(nome: string, email: string, perfis: Papel[], extra: Partial<UsuarioItem> = {}): UsuarioItem {
  return {
    id: `u-${Math.random().toString(36).slice(2, 10)}`,
    nome, email, perfis, ativo: true, deveTrocarSenha: false, criadoEm: minutos(60 * 24 * 40),
    ultimoLoginEm: minutos(180), ...extra,
  }
}

const SECRETARIAS_DEMO = [
  { id: 'sec-edu', codigo: 'SEDUC', nome: 'Educação', ativo: true },
  { id: 'sec-sau', codigo: 'SESAU', nome: 'Saúde', ativo: true },
  { id: 'sec-obr', codigo: 'SEINFRA', nome: 'Infraestrutura e Obras', ativo: true },
  { id: 'sec-adm', codigo: 'SEMAD', nome: 'Administração e Finanças', ativo: true },
]

const usuarios: UsuarioItem[] = [
  { ...novoUsuario('Maria Souza', 'maria.souza@rosario.gov.br', ['PREFEITO', 'ADMIN_LOCAL']), id: EU, ultimoLoginEm: minutos(1) },
  novoUsuario('Ana Beatriz Lima', 'ana.lima@rosario.gov.br', ['SECRETARIO'], { secretariaId: 'sec-edu', ultimoLoginEm: minutos(35) }),
  novoUsuario('Carlos Eduardo Pires', 'carlos.pires@rosario.gov.br', ['GESTOR_CONTRATO', 'FISCAL'], { secretariaId: 'sec-obr', ultimoLoginEm: minutos(60 * 26) }),
  novoUsuario('Daniela Ferraz', 'daniela.ferraz@rosario.gov.br', ['CONTROLE_INTERNO'], { ultimoLoginEm: minutos(60 * 24 * 3) }),
  novoUsuario('Eduardo Nogueira', 'eduardo.nogueira@rosario.gov.br', ['FINANCEIRO'], { ativo: false, ultimoLoginEm: minutos(60 * 24 * 41) }),
  novoUsuario('Fernanda Albuquerque', 'fernanda.albuquerque@rosario.gov.br', ['FISCAL'], { deveTrocarSenha: true, ultimoLoginEm: null }),
  novoUsuario('Gustavo Henrique Reis', 'gustavo.reis@rosario.gov.br', ['SECRETARIO', 'FISCAL'], { secretariaId: 'sec-sau', ultimoLoginEm: minutos(60 * 5) }),
  novoUsuario('Helena Castro', 'helena.castro@rosario.gov.br', ['GESTOR_CONTRATO'], { secretariaId: 'sec-sau', bloqueadoAte: new Date(Date.now() + 12 * 60_000).toISOString(), ultimoLoginEm: minutos(20) }),
  novoUsuario('Limpeza Modelo Ltda', 'rh@limpezamodelo.com.br', ['TERCEIRIZADA'], { fornecedorCnpj: '11222333000181', ultimoLoginEm: minutos(60 * 24 * 9) }),
  novoUsuario('Igor Matos', 'igor.matos@rosario.gov.br', ['CONTROLE_INTERNO', 'FISCAL'], { ativo: false }),
  novoUsuario('Juliana Prado', 'juliana.prado@rosario.gov.br', ['FINANCEIRO'], { ultimoLoginEm: minutos(60 * 48) }),
  novoUsuario('Kleber Santana', 'kleber.santana@rosario.gov.br', ['GESTOR_CONTRATO'], { secretariaId: 'sec-adm', ultimoLoginEm: minutos(60 * 24 * 12) }),
  novoUsuario('Larissa Duarte', 'larissa.duarte@rosario.gov.br', ['SECRETARIO'], { secretariaId: 'sec-adm', ultimoLoginEm: minutos(90) }),
  novoUsuario('Equipe SIG (master)', 'suporte@sig.exemplo.gov.br', ['MASTER', 'PREFEITO'], { ultimoLoginEm: minutos(60 * 6) }),
  novoUsuario('Marcos Vinícius Tavares', 'marcos.tavares@rosario.gov.br', ['PREFEITO'], { ultimoLoginEm: minutos(60 * 24 * 2) }),
]

const PERFIS: PerfilOpcao[] = ORDEM_PERFIS.filter((p) => p !== 'MASTER').map((codigo) => ({
  codigo,
  nome: PERFIL_INFO[codigo].rotulo,
}))

function senhaFalsa(): string {
  const a = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789'
  return Array.from({ length: 14 }, () => a[Math.floor(Math.random() * a.length)]).join('')
}

function listar(params: Record<string, unknown> = {}): Pagina<UsuarioItem> {
  const vazio = new URLSearchParams(window.location.search).get('vazio') === '1'
  const busca = String(params.busca ?? '').toLowerCase()
  const ativo = params.ativo === undefined ? undefined : params.ativo === true || params.ativo === 'true'
  const tamanho = Number(params.tamanho ?? 10)
  const pagina = Number(params.pagina ?? 0)
  const todos = vazio
    ? []
    : usuarios
        .filter((u) => (ativo === undefined ? true : u.ativo === ativo))
        .filter((u) => !busca || u.nome.toLowerCase().includes(busca) || u.email.toLowerCase().includes(busca))
        .sort((a, b) => a.nome.localeCompare(b.nome, 'pt-BR'))
  return {
    conteudo: todos.slice(pagina * tamanho, (pagina + 1) * tamanho).map((u) => ({ ...u })),
    pagina,
    tamanho,
    total: todos.length,
    totalPaginas: Math.ceil(todos.length / tamanho),
  }
}

// ------------------------------------------------------------------ adaptador

/** Papeis do login de demo: o e-mail escolhe o perfil para testar telas restritas (ex.: fiscal@..., gestor@...). */
const cargasDemo: import('@/types/api').CargaImportacao[] = []

function papeisDoLoginDemo(email: string): Papel[] {
  if (email.startsWith('fiscal')) return ['FISCAL']
  if (email.startsWith('gestor')) return ['GESTOR_CONTRATO']
  return ['PREFEITO', 'ADMIN_LOCAL']
}

function resposta(config: InternalAxiosRequestConfig, status: number, data: unknown): AxiosResponse {
  return { data, status, statusText: String(status), headers: {}, config }
}

function falha(config: InternalAxiosRequestConfig, status: number, problema: object): never {
  throw new AxiosError(`mock ${status}`, 'ERR_BAD_REQUEST', config, null, resposta(config, status, { status, ...problema }))
}

/** Numeros dos processos da fila demo (o lote mock precisa deles para a tela de resultado). */
const NUMEROS_DEMO: Record<string, string> = {
  'demo-verde': '2026/0123',
  'demo-amarelo': '2026/0131',
  'demo-vermelho': '2026/0138',
}
/** Lotes criados nesta sessao do mock. */
const LOTES_DEMO = new Map<string, { id: string; estado: string; itens: { processoId: string }[] } & Record<string, unknown>>()

// ------------------------------------------------------------------ contratos e comprovantes (demo)
// Datas relativas a hoje: os vencimentos da demo nao envelhecem. Contagens do alerta (alertasVencimento):
// 2 em 0-30 dias, 3 em 31-60, 4 em 61-90, 1 vencido sem encerramento.
const DIA_MS = 86_400_000

/** yyyy-MM-dd de hoje + n dias. */
function dataDeDemo(dias: number): string {
  return new Date(Date.now() + dias * DIA_MS).toISOString().slice(0, 10)
}

interface ContratoDef {
  id: string; numero: string; ano: number; objeto: string; tipoObjeto: string; modalidade: string
  secretariaCodigo: string; secretariaNome: string; fornecedorCnpj: string; fornecedorRazaoSocial: string
  valorInicial: number
  /** Percentual legal de acrescimo sobre o valor inicial (25 = 25%). */
  limitePct: number
  /** Fracao do limite ja consumida (0 a 1). */
  usoLimite: number
  /** Dias ate o fim da vigencia; negativo = ja venceu. */
  dias: number
  status?: StatusContrato
  gestor: string | null
  fiscal: string | null
}

const CONTRATOS_DEF: ContratoDef[] = [
  { id: 'ctr-0412', numero: '0412', ano: 2026, objeto: 'Manutenção e recapeamento de vias urbanas', tipoObjeto: 'OBRA', modalidade: 'PREGAO_ELETRONICO', secretariaCodigo: 'SEMOB', secretariaNome: 'Secretaria de Obras e Mobilidade', fornecedorCnpj: '12.345.678/0001-90', fornecedorRazaoSocial: 'Construtora Vale Norte Ltda', valorInicial: 2_480_000, limitePct: 25, usoLimite: 0.92, dias: 12, gestor: 'Ana Ribeiro', fiscal: 'Carlos Menezes' },
  { id: 'ctr-0398', numero: '0398', ano: 2026, objeto: 'Coleta e transporte de resíduos sólidos', tipoObjeto: 'SERVICO', modalidade: 'PREGAO_ELETRONICO', secretariaCodigo: 'SEMMA', secretariaNome: 'Secretaria de Meio Ambiente', fornecedorCnpj: '23.456.789/0001-01', fornecedorRazaoSocial: 'Ecoserv Coleta S/A', valorInicial: 1_920_000, limitePct: 25, usoLimite: 0.74, dias: 27, gestor: 'Ana Ribeiro', fiscal: null },
  { id: 'ctr-0433', numero: '0433', ano: 2026, objeto: 'Serviços de limpeza predial', tipoObjeto: 'SERVICO', modalidade: 'PREGAO_ELETRONICO', secretariaCodigo: 'SEMAD', secretariaNome: 'Secretaria de Administração', fornecedorCnpj: '34.567.890/0001-12', fornecedorRazaoSocial: 'Limpa Forte Serviços Ltda', valorInicial: 610_000, limitePct: 25, usoLimite: 0.1, dias: 33, gestor: null, fiscal: 'Carlos Menezes' },
  { id: 'ctr-0441', numero: '0441', ano: 2026, objeto: 'Fornecimento de medicamentos básicos', tipoObjeto: 'COMPRA', modalidade: 'DISPENSA', secretariaCodigo: 'SEMUS', secretariaNome: 'Secretaria de Saúde', fornecedorCnpj: '45.678.901/0001-23', fornecedorRazaoSocial: 'Farmacêutica Sol Ltda', valorInicial: 3_150_000, limitePct: 20, usoLimite: 0.35, dias: 45, gestor: 'Paulo Teixeira', fiscal: 'Juliana Prado' },
  { id: 'ctr-0457', numero: '0457', ano: 2026, objeto: 'Manutenção da iluminação pública', tipoObjeto: 'SERVICO', modalidade: 'PREGAO_ELETRONICO', secretariaCodigo: 'SEMOB', secretariaNome: 'Secretaria de Obras e Mobilidade', fornecedorCnpj: '56.789.012/0001-34', fornecedorRazaoSocial: 'Luz Urbana Engenharia Ltda', valorInicial: 1_200_000, limitePct: 25, usoLimite: 0.5, dias: 58, gestor: 'Ana Ribeiro', fiscal: 'Carlos Menezes' },
  { id: 'ctr-0369', numero: '0369', ano: 2025, objeto: 'Vigilância patrimonial das unidades escolares', tipoObjeto: 'SERVICO', modalidade: 'PREGAO_ELETRONICO', secretariaCodigo: 'SEMED', secretariaNome: 'Secretaria de Educação', fornecedorCnpj: '67.890.123/0001-45', fornecedorRazaoSocial: 'Guardião Segurança Ltda', valorInicial: 980_000, limitePct: 25, usoLimite: 0.2, dias: 64, gestor: null, fiscal: null },
  { id: 'ctr-0472', numero: '0472', ano: 2026, objeto: 'Transporte escolar da zona rural', tipoObjeto: 'SERVICO', modalidade: 'CONCORRENCIA', secretariaCodigo: 'SEMED', secretariaNome: 'Secretaria de Educação', fornecedorCnpj: '78.901.234/0001-56', fornecedorRazaoSocial: 'Rota Certa Transportes Ltda', valorInicial: 2_300_000, limitePct: 25, usoLimite: 0, dias: 72, gestor: 'Paulo Teixeira', fiscal: 'Juliana Prado' },
  { id: 'ctr-0380', numero: '0380', ano: 2025, objeto: 'Licenciamento de software de gestão tributária', tipoObjeto: 'SERVICO', modalidade: 'PREGAO_ELETRONICO', secretariaCodigo: 'SEFIN', secretariaNome: 'Secretaria de Finanças', fornecedorCnpj: '89.012.345/0001-67', fornecedorRazaoSocial: 'TecnoMuni Sistemas Ltda', valorInicial: 540_000, limitePct: 25, usoLimite: 0.8, dias: 81, gestor: 'Ana Ribeiro', fiscal: null },
  { id: 'ctr-0490', numero: '0490', ano: 2026, objeto: 'Locação de veículos leves', tipoObjeto: 'SERVICO', modalidade: 'PREGAO_ELETRONICO', secretariaCodigo: 'SEMAD', secretariaNome: 'Secretaria de Administração', fornecedorCnpj: '90.123.456/0001-78', fornecedorRazaoSocial: 'Frota Ágil Locadora Ltda', valorInicial: 410_000, limitePct: 25, usoLimite: 0.15, dias: 89, gestor: null, fiscal: 'Carlos Menezes' },
  { id: 'ctr-0301', numero: '0301', ano: 2025, objeto: 'Reforma da UBS Centro', tipoObjeto: 'OBRA', modalidade: 'CONCORRENCIA', secretariaCodigo: 'SEMUS', secretariaNome: 'Secretaria de Saúde', fornecedorCnpj: '01.234.567/0001-89', fornecedorRazaoSocial: 'Construtora Horizonte Ltda', valorInicial: 1_780_000, limitePct: 25, usoLimite: 0.5, dias: -6, gestor: null, fiscal: 'Juliana Prado' },
  { id: 'ctr-0210', numero: '0210', ano: 2026, objeto: 'Pavimentação de estradas vicinais', tipoObjeto: 'OBRA', modalidade: 'CONCORRENCIA', secretariaCodigo: 'SEOBRA', secretariaNome: 'Secretaria de Infraestrutura', fornecedorCnpj: '11.222.333/0001-44', fornecedorRazaoSocial: 'Pavi Rural Ltda', valorInicial: 5_400_000, limitePct: 25, usoLimite: 0.3, dias: 240, gestor: 'Paulo Teixeira', fiscal: null },
  { id: 'ctr-0102', numero: '0102', ano: 2024, objeto: 'Consultoria em planejamento urbano', tipoObjeto: 'SERVICO', modalidade: 'DISPENSA', secretariaCodigo: 'SEMOB', secretariaNome: 'Secretaria de Obras e Mobilidade', fornecedorCnpj: '22.333.444/0001-55', fornecedorRazaoSocial: 'Plano Cidade Consultoria', valorInicial: 300_000, limitePct: 25, usoLimite: 0, dias: -40, status: 'ENCERRADO', gestor: null, fiscal: null },
]

/** Espelha ContratoDto.Resposta. */
function contratosDemo(): ContratoItem[] {
  return CONTRATOS_DEF.map((d) => {
    const limiteValor = Math.round((d.valorInicial * d.limitePct) / 100)
    const acrescimo = Math.round(limiteValor * d.usoLimite)
    const pct = d.usoLimite * 100
    const nivel: NivelAlertaAditivo = pct >= 100 ? 'ESGOTADO' : pct >= 90 ? 'CRITICO' : pct >= 70 ? 'ATENCAO' : 'NORMAL'
    return {
      id: d.id, numero: d.numero, ano: d.ano, objeto: d.objeto, tipoObjeto: d.tipoObjeto, modalidade: d.modalidade, maoDeObraDedicada: false,
      secretariaCodigo: d.secretariaCodigo, secretariaNome: d.secretariaNome,
      fornecedorCnpj: d.fornecedorCnpj, fornecedorRazaoSocial: d.fornecedorRazaoSocial,
      valorInicial: d.valorInicial, valorAtual: d.valorInicial + acrescimo, acrescimoAcumulado: acrescimo,
      limiteAcrescimoPct: d.limitePct, limiteAcrescimoValor: limiteValor, saldoAcrescimo: limiteValor - acrescimo,
      nivelAlertaAditivo: nivel,
      vigenciaInicio: dataDeDemo(d.dias - 365), vigenciaFimAtual: dataDeDemo(d.dias), vigenciaMaximaLegal: dataDeDemo(d.dias + 180),
      diasParaVencimento: d.dias, status: d.status ?? 'VIGENTE',
      gestorUsuario: d.gestor, fiscalUsuario: d.fiscal, version: 1,
    }
  })
}

interface AditivoDef {
  tipo: TipoAditivo; status: StatusAditivo; valorVariacao: number | null
  /** Dias relativos a hoje; null = ainda nao assinado (rascunho). */
  assinaturaDias: number | null
  /** Se informado, o aditivo muda a vigencia para hoje + estes dias. */
  novaVigenciaDias?: number
  justificativa: string; baseLegal: string | null
}

const ADITIVOS_DEF: Record<string, AditivoDef[]> = {
  // a soma dos acrescimos vigentes (350.000 + 220.400) fecha o acrescimoAcumulado do contrato
  'ctr-0412': [
    { tipo: 'ACRESCIMO', status: 'VIGENTE', valorVariacao: 350_000, assinaturaDias: -120, justificativa: 'Inclusão de trechos de drenagem identificados na vistoria técnica.', baseLegal: 'Art. 125, I, Lei 14.133/2021' },
    { tipo: 'ACRESCIMO', status: 'VIGENTE', valorVariacao: 220_400, assinaturaDias: -30, justificativa: 'Reforço de pavimentação nas vias de acesso ao bairro Norte.', baseLegal: 'Art. 125, I, Lei 14.133/2021' },
  ],
  'ctr-0398': [
    { tipo: 'PRORROGACAO', status: 'VIGENTE', valorVariacao: null, assinaturaDias: -15, novaVigenciaDias: 27, justificativa: 'Prorrogação para concluir a licitação do novo lote de coleta.', baseLegal: 'Art. 107, Lei 14.133/2021' },
  ],
  'ctr-0433': [
    { tipo: 'ACRESCIMO', status: 'RASCUNHO', valorVariacao: 61_000, assinaturaDias: null, justificativa: 'Reforço de equipe em duas unidades, aguardando parecer jurídico.', baseLegal: 'Art. 125, I, Lei 14.133/2021' },
  ],
}

/** Espelha AditivoResposta, do mais antigo para o mais recente (o front ordena). */
function aditivosDemo(contratoId: string): AditivoItem[] {
  const contrato = contratosDemo().find((c) => c.id === contratoId)
  if (!contrato) return []
  return (ADITIVOS_DEF[contratoId] ?? []).map((d, i) => ({
    id: `${contratoId}-ad-${i + 1}`, contratoId, numeroAditivo: i + 1,
    tipo: d.tipo, status: d.status, valorVariacao: d.valorVariacao,
    novaVigenciaFim: d.novaVigenciaDias === undefined ? null : dataDeDemo(d.novaVigenciaDias),
    vigenciaFimAnterior: null,
    dataAssinatura: d.assinaturaDias === null ? null : dataDeDemo(d.assinaturaDias),
    justificativa: d.justificativa, baseLegal: d.baseLegal, contrato,
  }))
}

/** Pagina de ContratoController.listar: filtra por status e ordena por vigencia (asc por padrao). */
function listaContratosDemo(params: Record<string, unknown>): Pagina<ContratoItem> {
  const status = params.status as StatusContrato | undefined
  const [campoOrdem, direcao] = String(params.sort || 'vigenciaFimAtual,asc').split(',')
  const campo = (campoOrdem || 'vigenciaFimAtual') as keyof ContratoItem
  const sinal = direcao === 'desc' ? -1 : 1
  const tamanho = Number(params.size ?? 20)
  const pagina = Number(params.page ?? 0)
  const lista = contratosDemo()
    .filter((c) => !status || c.status === status)
    .sort((a, b) => {
      const va = String(a[campo] ?? '')
      const vb = String(b[campo] ?? '')
      return (va < vb ? -1 : va > vb ? 1 : 0) * sinal
    })
  const inicio = pagina * tamanho
  return {
    conteudo: lista.slice(inicio, inicio + tamanho), pagina, tamanho,
    total: lista.length, totalPaginas: Math.max(1, Math.ceil(lista.length / tamanho)),
  }
}

// ---- comprovantes: chave = contrato|competencia. Semeado com uma competencia em andamento.
const TIPOS_COMPROVANTE: TipoComprovante[] = ['GFIP', 'INSS', 'FGTS']
const COMPETENCIA_DEMO = new Date().toISOString().slice(0, 7)
const COMPROVANTES_DEMO = new Map<string, ComprovanteItem[]>()

function chaveComprovante(contratoId: string, competencia: string): string {
  return `${contratoId}|${competencia}`
}

function comprovanteNovo(contratoId: string, competencia: string, tipo: TipoComprovante): ComprovanteItem {
  return {
    id: `cmp-${contratoId}-${competencia}-${tipo.toLowerCase()}`, contratoId, competencia, tipo, status: 'PENDENTE',
    numeroDocumento: null, valorRecolhido: null, qtdColaboradores: null, arquivoNome: null, arquivoHashSha256: null,
    enviadoEm: null, enviadoPor: null, validadoEm: null, validadoPor: null, motivoRejeicao: null,
  }
}

COMPROVANTES_DEMO.set(chaveComprovante('ctr-0412', COMPETENCIA_DEMO), [
  {
    ...comprovanteNovo('ctr-0412', COMPETENCIA_DEMO, 'GFIP'), status: 'ENVIADO', numeroDocumento: 'GFIP-0412-COMP', valorRecolhido: 48210.5,
    qtdColaboradores: 186, arquivoNome: 'gfip-0412.pdf', arquivoHashSha256: 'sha256-mock-gfip',
    enviadoEm: new Date(Date.now() - 2 * 3600_000).toISOString(), enviadoPor: 'Ana Ribeiro',
  },
  comprovanteNovo('ctr-0412', COMPETENCIA_DEMO, 'INSS'),
  {
    ...comprovanteNovo('ctr-0412', COMPETENCIA_DEMO, 'FGTS'), status: 'VALIDADO', numeroDocumento: 'FGTS-0412-COMP', valorRecolhido: 19876.3,
    qtdColaboradores: 186, arquivoNome: 'fgts-0412.pdf', arquivoHashSha256: 'sha256-mock-fgts',
    enviadoEm: new Date(Date.now() - 26 * 3600_000).toISOString(), enviadoPor: 'Ana Ribeiro',
    validadoEm: new Date(Date.now() - 24 * 3600_000).toISOString(), validadoPor: 'Carlos Menezes',
  },
])

function comprovantesDoMock(contratoId: string, competencia: string): ComprovanteItem[] {
  return COMPROVANTES_DEMO.get(chaveComprovante(contratoId, competencia)) ?? []
}

function encontrarComprovante(id: string): { lista: ComprovanteItem[]; indice: number } | null {
  for (const lista of COMPROVANTES_DEMO.values()) {
    const indice = lista.findIndex((c) => c.id === id)
    if (indice >= 0) return { lista, indice }
  }
  return null
}

/** Espelha ComprovanteDto.Liberacao. Calculado: pendentes = comprovantes ainda nao VALIDADOS. */
function liberacaoDemo(contratoId: string, competencia: string): LiberacaoPagamento {
  const atuais = comprovantesDoMock(contratoId, competencia)
  const pendentes = TIPOS_COMPROVANTE.filter((t) => atuais.find((c) => c.tipo === t)?.status !== 'VALIDADO')
  const modo: LiberacaoPagamento['modo'] = contratoId === 'ctr-0412' ? 'BLOQUEIO' : 'ALERTA'
  const completos = pendentes.length === 0
  const pagamentoLiberado = completos || modo === 'ALERTA'
  let motivo = 'Os três comprovantes estão validados. A nota pode seguir para liquidação.'
  if (!completos) {
    motivo = modo === 'BLOQUEIO'
      ? `Falta validar ${pendentes.join(', ')}. A nota não pode ser liquidada.`
      : `Falta validar ${pendentes.join(', ')}. A nota segue para liquidação com alerta.`
  }
  return { contratoId, competencia, pagamentoLiberado, modo, pendentes, motivo }
}

const adaptador: AxiosAdapter = async (config: InternalAxiosRequestConfig) => {
  await new Promise((r) => setTimeout(r, 450))
  const url = config.url ?? ''
  const metodo = (config.method ?? 'get').toLowerCase()
  const corpo = typeof config.data === 'string' && config.data ? JSON.parse(config.data) : {}

  if (metodo === 'post' && url === '/api/v1/auth/login') {
    if (corpo.senha === 'bloqueio') {
      falha(config, 429, { codigo: 'CONTA_BLOQUEADA', detail: 'bloqueada', tentarNovamenteEmSegundos: 600 })
    }
    if (corpo.senha !== 'demo1234') {
      falha(config, 401, { codigo: 'CREDENCIAIS_INVALIDAS', detail: 'E-mail ou senha invalidos' })
    }
    return resposta(config, 200, criarToken(corpo.email, papeisDoLoginDemo(String(corpo.email))))
  }
  if (url === ROTAS_PAINEL.tema) {
    const dominio = String(config.params?.dominio ?? 'rosario')
    const tema = TEMAS[dominio]
    return tema ? resposta(config, 200, tema) : falha(config, 404, { codigo: 'NAO_ENCONTRADO' })
  }
  if (metodo === 'get' && /^\/api\/v1\/processos\/[^/]+\/linha-do-tempo$/.test(url ?? '')) {
    const processoId = decodeURIComponent((url ?? '').split('/')[4] ?? '')
    return resposta(config, 200, linhaDoTempoDemo(processoId))
  }
  if (metodo === 'get' && url === '/api/v1/assinatura/govbr/status') return resposta(config, 200, { disponivel: true })
  if (metodo === 'post' && url === '/api/v1/assinatura/govbr/autorizacao') {
    // demo: o "Gov.br" devolve na hora para o callback do proprio app, com o lote no state
    return resposta(config, 200, { authorization_uri: `${window.location.origin}/govbr/callback?code=demo&state=demo-${corpo.loteId}` })
  }
  if (metodo === 'post' && url === '/api/v1/assinatura/govbr/consolidar') {
    // o redirect recarrega a pagina e a memoria do mock se perde: sem o lote, devolve um concluido de 1 item
    const lote = LOTES_DEMO.get(String(corpo.state).replace(/^demo-/, '')) ?? {
      id: String(corpo.state).replace(/^demo-/, ''), estado: 'AGUARDANDO_AUTORIZACAO', criadoEm: new Date().toISOString(), autorizadoEm: null, totalItens: 1,
      itens: [{ processoId: 'demo-amarelo', numero: '2026/0131', versaoDocumento: 1, hashDocumento: 'sha256-mock', estado: 'PENDENTE', motivo: null }],
    }
    const concluido = { ...lote, estado: 'CONCLUIDO', itens: lote.itens.map((i) => ({ ...i, estado: 'ASSINADO' })) }
    LOTES_DEMO.set(lote.id, concluido)
    return resposta(config, 200, concluido)
  }
  const mAud = /^\/api\/v1\/processos\/([^/]+)\/auditoria$/.exec(url ?? '')
  if (metodo === 'get' && mAud) return resposta(config, 200, auditoriaDemo(decodeURIComponent(mAud[1] ?? '')))
  const mAnexos = /^\/api\/v1\/processos\/([^/]+)\/anexos(?:\/([^/]+)\/download)?$/.exec(url ?? '')
  if (mAnexos) {
    const pid = decodeURIComponent(mAnexos[1] ?? '')
    const lista = (ANEXOS_DEMO[pid] ??= [])
    if (metodo === 'get' && !mAnexos[2]) return resposta(config, 200, lista.map((a) => a.meta))
    if (metodo === 'get' && mAnexos[2]) {
      const a = lista.find((x) => x.meta.id === mAnexos[2])
      return a ? resposta(config, 200, a.blob) : falha(config, 404, { codigo: 'NAO_ENCONTRADO' })
    }
    if (metodo === 'post') {
      const arq = (config.data as FormData).get('arquivo') as File
      const ext = arq.name.split('.').pop()?.toLowerCase() ?? ''
      if (!['pdf', 'png', 'jpg', 'jpeg', 'txt', 'docx', 'xlsx'].includes(ext)) {
        return falha(config, 422, { codigo: 'ANEXO_TIPO', detail: 'Tipo de arquivo não aceito. Envie PDF, PNG, JPG, TXT, DOCX ou XLSX válidos.' })
      }
      const meta = { id: `anexo-${lista.length + 1}`, processoId: pid, nomeArquivo: arq.name, contentType: arq.type || 'application/octet-stream', tamanhoBytes: arq.size, hashSha256: '0'.repeat(64), enviadoPor: 'prefeito@demo', criadoEm: new Date().toISOString(), visualizavel: ['pdf', 'png', 'jpg', 'jpeg'].includes(ext) }
      lista.push({ meta, blob: arq })
      return resposta(config, 201, meta)
    }
  }
  if (metodo === 'get' && url === '/api/v1/despachos/fila') return resposta(config, 200, filaDespachoDemo())
  if (metodo === 'get' && url === '/api/v1/processos') return resposta(config, 200, listaProcessosDemo((config.params ?? {}) as Record<string, unknown>))
  if (metodo === 'post' && /^\/api\/v1\/processos\/[^/]+\/tramitar$/.test(url ?? '')) return resposta(config, 200, { ok: true })

  // Lote de assinatura (mock). Cenario: o VERMELHO e recusado na criacao (422 LOTE_RECUSADO);
  // o VERDE e ejetado na autorizacao por DOCUMENTO_ALTERADO (Auditoria de Hash); o AMARELO assina.
  if (metodo === 'post' && url === '/api/v1/lotes-assinatura') {
    const ids: string[] = corpo.processoIds ?? []
    const recusados = ids.filter((p) => p === 'demo-vermelho')
    if (recusados.length) {
      falha(config, 422, {
        codigo: 'LOTE_RECUSADO',
        detail: 'Há processos com pendências. Remova-os para criar o lote.',
        detalhes: { itens: recusados.map((p) => ({ processoId: p, numero: NUMEROS_DEMO[p], motivo: 'RISCO_VERMELHO' })) },
      })
    }
    const id = `lote-${Date.now()}`
    const lote = {
      id, estado: 'AGUARDANDO_AUTORIZACAO', criadoEm: new Date().toISOString(), autorizadoEm: null, totalItens: ids.length,
      itens: ids.map((p) => ({ processoId: p, numero: NUMEROS_DEMO[p] ?? p, versaoDocumento: 1, hashDocumento: 'sha256-mock', estado: 'PENDENTE', motivo: null })),
    }
    LOTES_DEMO.set(id, lote)
    return resposta(config, 201, lote)
  }
  const autorizarLote = url.match(/^\/api\/v1\/lotes-assinatura\/([^/]+)\/autorizar$/)
  if (metodo === 'post' && autorizarLote) {
    const lote = LOTES_DEMO.get(autorizarLote[1])
    if (!lote) falha(config, 404, { codigo: 'NAO_ENCONTRADO', detail: 'Lote não encontrado.' })
    const autorizado = {
      ...lote,
      estado: 'CONCLUIDO_COM_FALHAS',
      autorizadoEm: new Date().toISOString(),
      itens: lote.itens.map((i) =>
        i.processoId === 'demo-verde'
          ? { ...i, estado: 'FALHA', motivo: 'DOCUMENTO_ALTERADO' }
          : { ...i, estado: 'ASSINADO' },
      ),
    }
    LOTES_DEMO.set(autorizado.id, autorizado)
    return resposta(config, 200, autorizado)
  }

  // ---- exportacao em PDF (rotas /exportar): arquivo minimo so para exercitar o download na interface
  if (metodo === 'get' && (url.endsWith('/exportar') || url.endsWith('/dossie-tce'))) {
    const pdf = '%PDF-1.1\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 300 100]>>endobj\ntrailer<</Root 1 0 R>>\n%%EOF'
    return {
      ...resposta(config, 200, new Blob([pdf], { type: 'application/pdf' })),
      headers: { 'content-disposition': 'attachment; filename="relatorio-demonstracao.pdf"' },
    }
  }

  if (metodo === 'get' && url === ROTA_PROJECAO_FISCAL) return resposta(config, 200, projecaoFiscalDemo())
  if (metodo === 'get' && url === ROTA_LICITACOES) return resposta(config, 200, licitacoesDemo())
  if (metodo === 'post' && url === ROTAS_SIMULADOR.cenario) {
    const corpo = typeof config.data === 'string' ? JSON.parse(config.data) : (config.data ?? {})
    return resposta(config, 200, simuladorDemo(corpo))
  }
  if (metodo === 'get' && url === ROTAS_SIMULADOR.cenarios) return resposta(config, 200, [])
  if (metodo === 'get' && url === ROTA_RADAR_CONTRATOS) return resposta(config, 200, radarContratosDemo())

  // ---- carga de planilhas (ImportacaoController): resultado simulado, nada e gravado
  if (metodo === 'post' && url === ROTAS_IMPORTACAO.carga) {
    const corpo = config.data as FormData
    const arquivo = corpo.get('arquivo') as File | null
    const modulo = String(corpo.get('modulo') ?? 'FOLHA')
    const entrada = { cargaId: crypto.randomUUID(), modulo, competencia: `${String(corpo.get('competencia'))}-01`, totalLinhas: 502, importadas: 500, comErro: 2,
      erros: [{ linha: 17, mensagem: 'Valor inválido na coluna "bruto".' }, { linha: 341, mensagem: 'Secretaria vazia.' }], errosTruncados: false }
    cargasDemo.unshift({ id: entrada.cargaId, modulo: modulo as never, competencia: entrada.competencia, secretaria: null,
      arquivoNome: arquivo?.name ?? 'planilha.xlsx', totalLinhas: 502, importadas: 500, comErro: 2, usuario: 'demo@sig.gov.br', criadoEm: new Date().toISOString() })
    return resposta(config, 200, entrada)
  }
  if (metodo === 'get' && url === ROTAS_IMPORTACAO.cargas) return resposta(config, 200, cargasDemo)
  if (metodo === 'get' && url === ROTAS_IMPORTACAO.secretarias) return resposta(config, 200, SECRETARIAS_DEMO)

  // ---- modulos fiscais (FiscalController). ?fiscal=vazio na URL do app simula municipio sem dados (404)
  if (metodo === 'get' && Object.values(ROTAS_FISCAL).includes(url as never)) {
    if (new URLSearchParams(window.location.search).get('fiscal') === 'vazio') {
      falha(config, 404, { title: 'Nao encontrado', detail: 'Sem dados fiscais', codigo: 'RECURSO_NAO_ENCONTRADO' })
    }
    if (url === ROTAS_FISCAL.arrecadacao) return resposta(config, 200, fiscalArrecadacaoDemo())
    if (url === ROTAS_FISCAL.dividaAtiva) return resposta(config, 200, fiscalDividaAtivaDemo())
    if (url === ROTAS_FISCAL.execucao) return resposta(config, 200, fiscalExecucaoDemo())
    return resposta(config, 200, fiscalFolhaDemo())
  }

  if (url === ROTAS_PAINEL.lrf) return resposta(config, 200, lrf())
  if (url === ROTAS_PAINEL.alertas) return resposta(config, 200, alertas)
  if (metodo === 'get' && url === '/api/v1/escalonamento/alertas') return resposta(config, 200, alertasAntiGavetaDemo())
  if (metodo === 'get' && url === ROTAS_PAINEL.antiGavetaResumo) {
    const demo = alertasAntiGavetaDemo()
    return resposta(config, 200, {
      geradoEm: demo.geradoEm,
      processosTravados: demo.processosTravados,
      cobrancas24h: demo.cobrancas24h,
      aguardandoEntrega: demo.aguardandoEntrega,
    })
  }

  // ---- contratos (ContratoController)
  if (metodo === 'get' && url === '/api/v1/contratos') {
    return resposta(config, 200, listaContratosDemo((config.params ?? {}) as Record<string, unknown>))
  }
  const rotaContrato = url.match(/^\/api\/v1\/contratos\/([^/]+)(\/aditivos)?$/)
  if (metodo === 'get' && rotaContrato) {
    const id = decodeURIComponent(rotaContrato[1])
    if (!contratosDemo().some((c) => c.id === id)) {
      return falha(config, 404, { codigo: 'NAO_ENCONTRADO', detail: 'Contrato não encontrado.' })
    }
    return resposta(config, 200, rotaContrato[2] ? aditivosDemo(id) : contratosDemo().find((c) => c.id === id))
  }

  // ---- comprovantes (ComprovanteController)
  if (metodo === 'get' && url === '/api/v1/comprovantes') {
    const p = (config.params ?? {}) as Record<string, string>
    return resposta(config, 200, comprovantesDoMock(p.contratoId, p.competencia))
  }
  if (metodo === 'get' && url === '/api/v1/comprovantes/liberacao') {
    const p = (config.params ?? {}) as Record<string, string>
    return resposta(config, 200, liberacaoDemo(p.contratoId, p.competencia))
  }
  if (metodo === 'post' && url === '/api/v1/comprovantes/competencias') {
    const chave = chaveComprovante(String(corpo.contratoId), String(corpo.competencia))
    if (!COMPROVANTES_DEMO.has(chave)) {
      COMPROVANTES_DEMO.set(chave, TIPOS_COMPROVANTE.map((t) => comprovanteNovo(corpo.contratoId, corpo.competencia, t)))
    }
    return resposta(config, 200, COMPROVANTES_DEMO.get(chave))
  }
  const acaoComprovante = url.match(/^\/api\/v1\/comprovantes\/([^/]+)\/(validar|rejeitar)$/)
  if (metodo === 'post' && acaoComprovante) {
    const id = decodeURIComponent(acaoComprovante[1])
    const acao = acaoComprovante[2]
    const achado = encontrarComprovante(id)
    if (!achado) return falha(config, 404, { codigo: 'NAO_ENCONTRADO', detail: 'Comprovante não encontrado.' })
    const atual = achado.lista[achado.indice]
    if (atual.status !== 'ENVIADO') {
      return falha(config, 422, {
        codigo: 'TRANSICAO_INVALIDA',
        detail: `Só é possível ${acao === 'validar' ? 'validar' : 'rejeitar'} um comprovante enviado.`,
      })
    }
    let novo: ComprovanteItem
    if (acao === 'validar') {
      novo = { ...atual, status: 'VALIDADO', validadoEm: new Date().toISOString(), validadoPor: 'Usuário demo', motivoRejeicao: null }
    } else {
      const motivo = String(corpo.motivo ?? '').trim()
      if (motivo.length < 5 || motivo.length > 2000) {
        return falha(config, 422, { codigo: 'MOTIVO_INVALIDO', detail: 'Informe o motivo da rejeição (de 5 a 2000 caracteres).' })
      }
      novo = { ...atual, status: 'REJEITADO', motivoRejeicao: motivo }
    }
    achado.lista[achado.indice] = novo
    return resposta(config, 200, novo)
  }
  if (url === ROTAS_PAINEL.resumo) {
    // mesmos numeros do alerta de demo: 2 + 3 + 4 = 9 contratos em 90 dias; 1 vencido sem encerramento
    return resposta(config, 200, {
      referencia: new Date().toISOString().slice(0, 10),
      riscoParalisacao: { ate30Dias: 2, de31a60Dias: 3, de61a90Dias: 4, total: 9, vencidosSemEncerramento: 1 },
      volumeDespachosMes: { mes: new Date().toISOString().slice(0, 7), processos: 37 },
    })
  }

  // ---- gestao de acessos
  if (metodo === 'get' && url === '/api/v1/usuarios') return resposta(config, 200, listar(config.params))
  if (metodo === 'get' && url === '/api/v1/usuarios/perfis') return resposta(config, 200, PERFIS)

  if (metodo === 'post' && url === '/api/v1/usuarios') {
    const email = String(corpo.email).trim().toLowerCase()
    if (usuarios.some((u) => u.email === email) || email === 'repetido@x.gov.br') {
      falha(config, 409, { codigo: 'CONFLITO', detail: `Já existe um usuário com o e-mail ${email}` })
    }
    const criado = novoUsuario(String(corpo.nome).trim(), email, corpo.perfis, {
      deveTrocarSenha: true,
      ultimoLoginEm: null,
      fornecedorCnpj: corpo.fornecedorCnpj ?? null,
      telefoneWhatsapp: corpo.telefoneWhatsapp ?? null,
      secretariaId: corpo.secretariaId ?? null,
      criadoEm: new Date().toISOString(),
    })
    usuarios.push(criado)
    return resposta(config, 201, { usuario: { ...criado }, senhaTemporaria: senhaFalsa() })
  }

  const contato = url.match(/^\/api\/v1\/usuarios\/([^/]+)\/contato$/)
  if (metodo === 'put' && contato) {
    const alvo = usuarios.find((u) => u.id === contato[1])
    if (!alvo) falha(config, 404, { codigo: 'NAO_ENCONTRADO', detail: 'Usuário não encontrado' })
    alvo!.telefoneWhatsapp = corpo.telefoneWhatsapp ?? null
    return resposta(config, 200, { ...alvo })
  }

  const status = url.match(/^\/api\/v1\/usuarios\/([^/]+)\/status$/)
  if (metodo === 'put' && status) {
    const alvo = usuarios.find((u) => u.id === status[1])
    if (!alvo) falha(config, 404, { codigo: 'NAO_ENCONTRADO', detail: 'Usuário não encontrado' })
    if (alvo!.id === EU && corpo.ativo === false) {
      falha(config, 422, { codigo: 'NAO_PODE_INATIVAR_A_SI_MESMO', detail: 'Você não pode inativar a sua própria conta' })
    }
    alvo!.ativo = corpo.ativo
    if (corpo.ativo) alvo!.bloqueadoAte = null
    return resposta(config, 200, { ...alvo })
  }

  const secretariaUrl = url.match(/^\/api\/v1\/usuarios\/([^/]+)\/secretaria$/)
  if (metodo === 'put' && secretariaUrl) {
    const alvo = usuarios.find((u) => u.id === secretariaUrl[1])
    if (!alvo) falha(config, 404, { codigo: 'NAO_ENCONTRADO', detail: 'Usuário não encontrado' })
    alvo!.secretariaId = corpo.secretariaId ?? null
    return resposta(config, 200, { ...alvo })
  }

  const perfisUrl = url.match(/^\/api\/v1\/usuarios\/([^/]+)\/perfis$/)
  if (metodo === 'put' && perfisUrl) {
    const alvo = usuarios.find((u) => u.id === perfisUrl[1])
    if (!alvo) falha(config, 404, { codigo: 'NAO_ENCONTRADO', detail: 'Usuário não encontrado' })
    const novos = corpo.perfis as Papel[]
    if (alvo!.perfis.includes('MASTER') || novos.includes('MASTER')) {
      falha(config, 403, { codigo: 'ACESSO_NEGADO', detail: 'Somente um administrador master pode gerenciar esta conta' })
    }
    if (alvo!.id === EU && ['ADMIN_LOCAL'].some((p) => alvo!.perfis.includes(p as Papel) && !novos.includes(p as Papel))) {
      falha(config, 422, { codigo: 'NAO_PODE_REMOVER_O_PROPRIO_ACESSO_ADMINISTRATIVO', detail: 'Você não pode remover o seu próprio perfil ADMIN_LOCAL. Peça a outro administrador.' })
    }
    if (novos.includes('TERCEIRIZADA') && novos.length > 1) {
      falha(config, 422, { codigo: 'TERCEIRIZADA_EXCLUSIVO', detail: 'Usuário de empresa terceirizada não pode ter outros perfis' })
    }
    if (novos.includes('TERCEIRIZADA') && !corpo.fornecedorCnpj && !alvo!.fornecedorCnpj) {
      falha(config, 422, { codigo: 'CNPJ_OBRIGATORIO', detail: 'Informe o CNPJ da empresa para o perfil de terceirizada' })
    }
    if (corpo.secretariaId) alvo!.secretariaId = corpo.secretariaId
    if ((novos.includes('SECRETARIO') || novos.includes('GESTOR_CONTRATO')) && !alvo!.secretariaId) {
      falha(config, 422, { codigo: 'SECRETARIA_OBRIGATORIA', detail: 'Informe a secretaria: secretário e gestor de contrato atuam só na própria secretaria' })
    }
    alvo!.perfis = novos
    alvo!.fornecedorCnpj = novos.includes('TERCEIRIZADA') ? (corpo.fornecedorCnpj ?? alvo!.fornecedorCnpj ?? null) : null
    return resposta(config, 200, { ...alvo })
  }

  const redefinir = url.match(/^\/api\/v1\/usuarios\/([^/]+)\/redefinir-senha$/)
  if (metodo === 'post' && redefinir) {
    const alvo = usuarios.find((u) => u.id === redefinir[1])
    if (!alvo) falha(config, 404, { codigo: 'NAO_ENCONTRADO', detail: 'Usuário não encontrado' })
    alvo!.deveTrocarSenha = true
    alvo!.bloqueadoAte = null
    return resposta(config, 200, { senhaTemporaria: senhaFalsa() })
  }

  if (metodo === 'put' && url === '/api/v1/usuarios/me/senha') {
    if (corpo.senhaAtual !== 'demo1234') {
      falha(config, 422, { codigo: 'SENHA_ATUAL_INCORRETA', detail: 'A senha atual está incorreta' })
    }
    return resposta(config, 204, null)
  }

  return falha(config, 404, { codigo: 'NAO_ENCONTRADO', detail: 'Rota inexistente no mock' })
}

export function instalarMocks() {
  api.defaults.adapter = adaptador
}

/** Painel do Anti-Gaveta (mock): uma cobranca entregue, uma sem destinatario (com erro) e uma ainda na fila. */
function alertasAntiGavetaDemo(): AlertasAntiGaveta {
  const h = 3600_000
  const agora = Date.now()
  const base = { prioridade: 'VIP', mesa: 'GABINETE', statusAtual: 'AGUARDANDO_DECISAO_EXECUTIVA', degrau: 1, horasLimite: 24, canal: 'WHATSAPP', entrouNaMesaEm: new Date(agora - 25 * h).toISOString() }
  return {
    geradoEm: new Date(agora).toISOString(),
    processosTravados: 2,
    cobrancas24h: 3,
    aguardandoEntrega: 2,
    itens: [
      { ...base, disparoId: 'd-3', processoId: 'demo-verde', numero: '2026/0123', tipo: 'ADITIVO', papelCobrado: 'SECRETARIO', disparadoEm: new Date(agora - 1 * h).toISOString(), aindaNaMesa: true, situacaoEntrega: 'COM_ERRO', motivoErro: 'Nenhum usuário com esse papel tem WhatsApp cadastrado', entregueEm: null },
      { ...base, disparoId: 'd-2', processoId: 'demo-amarelo', numero: '2026/0131', tipo: 'ADITIVO', papelCobrado: 'PREFEITO', disparadoEm: new Date(agora - 3 * h).toISOString(), aindaNaMesa: true, situacaoEntrega: 'PENDENTE', motivoErro: null, entregueEm: null },
      { ...base, disparoId: 'd-1', processoId: 'demo-vermelho', numero: '2026/0138', tipo: 'ADITIVO', papelCobrado: 'SECRETARIO', disparadoEm: new Date(agora - 20 * h).toISOString(), aindaNaMesa: false, situacaoEntrega: 'ENTREGUE', motivoErro: null, entregueEm: new Date(agora - 20 * h + 30_000).toISOString() },
    ],
  }
}

/** Processo da fila sem nenhuma movimentacao anterior (testa o estado vazio da linha do tempo). */
const PROCESSO_SEM_HISTORICO = 'demo-vermelho'

/** /processos/demo: aditivo parado no Gabinete ha quase 3 dias (mesmo cenario da V7). */
function linhaDoTempoDemo(processoId: string): LinhaDoTempoResposta {
  const h = 3600_000
  const agora = Date.now()
  const t1 = agora - 9 * 24 * h + (2 * 24 + 4) * h
  const t2 = t1 + (2 * 24 + 18) * h
  const t3 = t2 + (24 + 3) * h
  const iso = (ms: number) => new Date(ms).toISOString()
  const semHistorico = processoId === PROCESSO_SEM_HISTORICO
  const dentroDoPrazo = processoId === 'demo-amarelo'
  return {
    processo: {
      id: processoId, numero: NUMEROS_DEMO[processoId] ?? '2026/0123', tipo: 'ADITIVO', prioridade: 'VIP',
      assunto: 'Aditivo de prazo da pavimentação asfáltica (Contrato 087/2024)',
      statusAtual: 'AGUARDANDO_DECISAO_EXECUTIVA', mesaAtual: 'GABINETE', entrouNaMesaEm: iso(t3), prazoFinal: iso(t3 + 24 * h),
    },
    etapas: semHistorico ? [] : [
      { id: '1', status: 'ELABORACAO', mesa: 'GESTAO_CONTRATOS', acao: 'ENVIAR', atorId: 'a', atorNome: 'Gestor de Contratos', proximoStatus: 'PARECER_JURIDICO', proximaMesa: 'PROCURADORIA', tempoNaMesaSegundos: (2 * 24 + 4) * 3600, despachadoEm: iso(t1) },
      { id: '2', status: 'PARECER_JURIDICO', mesa: 'PROCURADORIA', acao: 'EMITIR_PARECER', atorId: 'b', atorNome: 'Procurador Municipal', proximoStatus: 'ANALISE_CONTROLE_INTERNO', proximaMesa: 'CONTROLE_INTERNO', tempoNaMesaSegundos: (2 * 24 + 18) * 3600, despachadoEm: iso(t2) },
      { id: '3', status: 'ANALISE_CONTROLE_INTERNO', mesa: 'CONTROLE_INTERNO', acao: 'CONCLUIR_ANALISE', atorId: 'c', atorNome: 'Controlador Interno', proximoStatus: 'AGUARDANDO_DECISAO_EXECUTIVA', proximaMesa: 'GABINETE', tempoNaMesaSegundos: 27 * 3600, despachadoEm: iso(t3) },
    ],
    // demo-amarelo: pendente DENTRO do prazo (no tom ambar da linha); os demais ja passaram do prazo (vermelho)
    atual: {
      status: 'AGUARDANDO_DECISAO_EXECUTIVA', mesa: 'GABINETE', desde: iso(t3), tempoDecorridoSegundos: Math.floor((agora - t3) / 1000),
      prazoFinal: iso(dentroDoPrazo ? agora + 20 * h : t3 + 24 * h), atrasado: !dentroDoPrazo,
    },
  }
}

/** GET /api/v1/processos (dev:mock): paginado, do prazo mais curto para o mais longo; sem prazo por ultimo. */
function listaProcessosDemo(params: Record<string, unknown>): Pagina<ProcessoResumo> {
  const h = 3600_000
  const agora = Date.now()
  const iso = (ms: number) => new Date(ms).toISOString()
  const todos: ProcessoResumo[] = [
    { id: 'demo-vermelho', numero: '2026/0138', tipo: 'ADITIVO', assunto: 'Reajuste do contrato de coleta de resíduos sólidos', prioridade: 'VIP', statusAtual: 'AGUARDANDO_DECISAO_EXECUTIVA', mesaAtual: 'GABINETE', entrouNaMesaEm: iso(agora - 30 * h), prazoFinal: iso(agora - 6 * h) },
    { id: 'demo-amarelo', numero: '2026/0131', tipo: 'ADITIVO', assunto: 'Aditivo de prazo da pavimentação asfáltica (Contrato 087/2024)', prioridade: 'VIP', statusAtual: 'AGUARDANDO_DECISAO_EXECUTIVA', mesaAtual: 'GABINETE', entrouNaMesaEm: iso(agora - 4 * h), prazoFinal: iso(agora + 20 * h) },
    { id: 'demo-verde', numero: '2026/0123', tipo: 'ADITIVO', assunto: 'Acréscimo de quantitativos da merenda escolar', prioridade: 'NORMAL', statusAtual: 'PARECER_JURIDICO', mesaAtual: 'PROCURADORIA', entrouNaMesaEm: iso(agora - 60 * h), prazoFinal: iso(agora + 3 * 24 * h) },
    { id: 'demo-sem-prazo', numero: '2026/0150', tipo: 'ADITIVO', assunto: 'Supressão parcial de itens da locação de veículos', prioridade: 'NORMAL', statusAtual: 'ELABORACAO', mesaAtual: 'GESTAO_CONTRATOS', entrouNaMesaEm: iso(agora - 2 * 24 * h), prazoFinal: null },
  ]
  const ordenados = [...todos].sort((a, b) => {
    if (!a.prazoFinal) return 1
    if (!b.prazoFinal) return -1
    return a.prazoFinal < b.prazoFinal ? -1 : a.prazoFinal > b.prazoFinal ? 1 : 0
  })
  const tamanho = Number(params.size ?? 20)
  const pagina = Number(params.page ?? 0)
  const inicio = pagina * tamanho
  return {
    conteudo: ordenados.slice(inicio, inicio + tamanho), pagina, tamanho,
    total: ordenados.length, totalPaginas: Math.max(1, Math.ceil(ordenados.length / tamanho)),
  }
}

/** /despachos (dev:mock): tres cards, um por cor do semaforo do Escudo de Risco (mesmos processos da V8). */
function filaDespachoDemo(): FilaDespacho {
  const h = 3600_000
  const agora = Date.now()
  const base = { tipo: 'ADITIVO', prioridade: 'NORMAL' as const, statusAtual: 'AGUARDANDO_DECISAO_EXECUTIVA', mesaAtual: 'GABINETE', entrouNaMesaEm: new Date(agora - 5 * h).toISOString(), prazoFinal: new Date(agora + 67 * h).toISOString(), atrasado: false }
  const acoes = (podeEnfileirar: boolean) => [
    { acao: 'ENFILEIRAR', proximoStatus: 'AGUARDANDO_ASSINATURA', habilitada: podeEnfileirar, motivoBloqueio: podeEnfileirar ? null : 'Bloqueado pelo Escudo de Risco: ha um achado vermelho neste processo' },
    { acao: 'DEVOLVER', proximoStatus: 'ELABORACAO', habilitada: true, motivoBloqueio: null },
  ]
  return {
    total: 3,
    itens: [
      {
        ...base, processoId: 'demo-verde', numero: '2026/0123', prioridade: 'VIP', atrasado: true, prazoFinal: new Date(agora - 2 * h).toISOString(),
        assunto: 'Aditivo de prazo da pavimentação asfáltica (Contrato 087/2024)', valor: 1925000,
        contrato: { id: 'c1', numero: '087/2024', objeto: 'Execução de obras de pavimentação asfáltica e recapeamento de vias urbanas.', fornecedor: 'Pavimentadora Baía de São Marcos Engenharia Ltda.', secretaria: 'Secretaria Municipal de Obras' },
        risco: { nivel: 'VERDE', achados: [] }, acoes: acoes(true),
      },
      {
        ...base, processoId: 'demo-amarelo', numero: '2026/0131',
        assunto: 'Aditivo de quantitativo da merenda escolar (Contrato 112/2025)', valor: 2700000,
        contrato: { id: 'c2', numero: '112/2025', objeto: 'Fornecimento parcelado de gêneros alimentícios para a alimentação escolar.', fornecedor: 'Distribuidora Ilha do Amor Alimentos Ltda.', secretaria: 'Secretaria Municipal de Educação' },
        risco: { nivel: 'AMARELO', achados: [{ regra: 'LIMITE_ADITIVO', nivel: 'AMARELO', titulo: 'Perto do teto de aditivos', detalhe: 'Com este aditivo, os acréscimos chegam a 21,1% do valor inicial do contrato 112/2025, para um teto de 25% (84,4% do teto usado).', fundamento: 'Lei 14.133/2021, art. 125', metricas: {} }] },
        acoes: acoes(true),
      },
      {
        ...base, processoId: 'demo-vermelho', numero: '2026/0138',
        assunto: 'Aditivo de valor do sistema de gestão pública (Contrato 056/2025)', valor: 1400000,
        contrato: { id: 'c3', numero: '056/2025', objeto: 'Licenciamento de sistema de gestão pública, com suporte técnico e hospedagem em nuvem.', fornecedor: 'Tecnologia Reviver Sistemas Ltda.', secretaria: 'Secretaria Municipal de Administração' },
        risco: { nivel: 'VERMELHO', achados: [{ regra: 'LIMITE_ADITIVO', nivel: 'VERMELHO', titulo: 'Estoura o teto de aditivos', detalhe: 'Com este aditivo, os acréscimos chegam a 33,3% do valor inicial do contrato 056/2025, para um teto de 25% (133,3% do teto usado).', fundamento: 'Lei 14.133/2021, art. 125', metricas: {} }] },
        acoes: acoes(false),
      },
    ],
  }
}

/** Anexos enviados na sessao demo (memoria; somem ao recarregar). */
const ANEXOS_DEMO: Record<string, { meta: Record<string, unknown>; blob: Blob }[]> = {}

/** Trilha demo: o que a V7/V19 gravariam para o processo (despachos reais da linha do tempo + um anexo, se houver). */
function auditoriaDemo(processoId: string) {
  const linha = linhaDoTempoDemo(processoId)
  const eventos = linha.etapas.map((e, n) => ({
    id: `aud-${n}`, acao: 'DESPACHO', categoria: 'DESPACHO', descricao: 'Despacho',
    usuarioEmail: e.atorNome ? `${e.atorNome.toLowerCase().replace(/\s+/g, '.')}@demo.gov.br` : null,
    detalhe: `${e.acao} · ${e.mesa}`, dataHora: e.despachadoEm,
  }))
  const anexos = ANEXOS_DEMO[processoId] ?? []
  anexos.forEach((a, n) => eventos.push({ id: `aud-a${n}`, acao: 'ANEXO_ENVIADO', categoria: 'ANEXO', descricao: 'Anexo enviado', usuarioEmail: 'prefeito@demo', detalhe: `${a.meta.nomeArquivo} · ${a.meta.tamanhoBytes} bytes`, dataHora: String(a.meta.criadoEm) }))
  return eventos.sort((a, b) => a.dataHora.localeCompare(b.dataHora))
}
