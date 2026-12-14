/** Contratos de dados da API do SIG (espelham os DTOs do backend). */

/** Papeis do SIG (claim "roles" do JWT), os mesmos usados nos @PreAuthorize do backend. */
export type Papel =
  | 'PREFEITO'
  | 'SECRETARIO'
  | 'GESTOR_CONTRATO'
  | 'FISCAL'
  | 'CONTROLE_INTERNO'
  | 'FINANCEIRO'
  | 'TERCEIRIZADA'
  | 'ADMIN_LOCAL'
  | 'MASTER'

/** RFC 7807 (application/problem+json) como o ApiExceptionHandler devolve. */
export interface ProblemDetail {
  type?: string
  title?: string
  status: number
  detail?: string
  /** Codigo estavel de negocio: VALIDACAO, CREDENCIAIS_INVALIDAS, CONTA_BLOQUEADA, LIMITE_ADITIVO_EXCEDIDO... */
  codigo?: string
  /** Presente em 422 (ex.: saldoDisponivel, limiteAcrescimo, acrescimoAcumulado, solicitado). */
  detalhes?: Record<string, unknown>
  /** Presente em 400 de validacao. */
  erros?: { campo: string; mensagem: string }[]
  /** Presente em 429 (CONTA_BLOQUEADA). */
  tentarNovamenteEmSegundos?: number
}

/** POST /api/v1/auth/login. `dominio` e o subdominio do municipio (ex.: "rosario"). */
export interface LoginRequest {
  email: string
  senha: string
  dominio?: string
}

export interface UsuarioResumo {
  id: string
  tenantId: string
  nome: string
  email: string
  perfis: Papel[]
  fornecedorCnpj?: string | null
  deveTrocarSenha?: boolean
}

export interface LoginResposta {
  accessToken: string
  tokenType: 'Bearer'
  expiraEm: string
  usuario: UsuarioResumo
}

/** GET /api/v1/contratos/alertas. Contagens CUMULATIVAS: ate30Dias esta contido em ate60Dias, e assim por diante. */
export interface AlertasVencimento {
  referencia: string
  ate30Dias: number
  ate60Dias: number
  ate90Dias: number
  vencidosSemEncerramento: number
}

/** GET /api/v1/dashboard/resumo. Faixas JA SEPARADAS (ate30 + de31a60 + de61a90 = total). */
export interface RiscoParalisacaoResumo {
  ate30Dias: number
  de31a60Dias: number
  de61a90Dias: number
  total: number
  vencidosSemEncerramento: number
}

export interface DashboardResumo {
  referencia: string
  riscoParalisacao: RiscoParalisacaoResumo
  volumeDespachosMes: { mes: string; processos: number }
}

/** GET /api/v1/escalonamento/alertas: cobrancas emitidas pelo Anti-Gaveta e a entrega de cada uma. */
export interface AlertaAntiGavetaItem {
  disparoId: string
  processoId: string
  numero: string
  tipo: string
  prioridade: string
  mesa: string
  statusAtual: string
  degrau: number
  horasLimite: number
  papelCobrado: Papel
  canal: string
  disparadoEm: string
  entrouNaMesaEm: string
  /** false: o processo ja saiu da mesa que gerou a cobranca */
  aindaNaMesa: boolean
  situacaoEntrega: 'ENTREGUE' | 'COM_ERRO' | 'PENDENTE'
  motivoErro: string | null
  entregueEm: string | null
}

export interface AlertasAntiGaveta {
  geradoEm: string
  processosTravados: number
  cobrancas24h: number
  aguardandoEntrega: number
  itens: AlertaAntiGavetaItem[]
}

/** GET /api/v1/escalonamento/resumo: so contagens, sem nenhum processo nominal. Unico trecho em cache offline. */
export interface ResumoAntiGaveta {
  geradoEm: string
  processosTravados: number
  cobrancas24h: number
  aguardandoEntrega: number
}

/** GET /api/v1/executivo/lrf. Calculado no backend a partir de lrf_apuracao_mensal. */
export interface LrfResumo {
  /** Primeiro dia do mes da apuracao (yyyy-MM-dd). */
  competencia: string
  /** Despesa de pessoal / RCL dos ultimos 12 meses, em % (ex.: 51.8). */
  percentualPessoal: number
  /** Limite maximo do Executivo (54). */
  limitePct: number
  /** % DO LIMITE em que o alerta dispara (90 => 48,6% da RCL). */
  alertaPct: number
  /** % DO LIMITE do limite prudencial (95 => 51,3% da RCL). */
  prudencialPct: number
  nivel?: 'OK' | 'ALERTA' | 'PRUDENCIAL' | 'EXCEDIDO'
  rcl12m: number
  despesaPessoal12m: number
  /** Quanto ainda cabe sob o limite, em R$ (negativo = excedido). */
  folgaReais?: number
}

/**
 * GET /api/v1/tenant/tema (publica com ?dominio=, autenticada sem ele).
 * As cores sao validadas de novo no cliente (#RRGGBB) antes de chegarem ao CSS.
 */
export interface TemaTenant {
  nome: string
  brasaoUrl?: string | null
  cores: {
    primaria: string
    secundaria?: string | null
  }
}

/** Envelope de paginacao da API (PaginaResponse). `pagina` e base 0. */
export interface Pagina<T> {
  conteudo: T[]
  pagina: number
  tamanho: number
  total: number
  totalPaginas: number
}

/** GET /api/v1/usuarios (somente ADMIN_LOCAL e MASTER). */
export interface UsuarioItem {
  id: string
  nome: string
  email: string
  ativo: boolean
  perfis: Papel[]
  fornecedorCnpj?: string | null
  /** Secretaria do usuario (SECRETARIO e GESTOR_CONTRATO atuam so nela). */
  secretariaId?: string | null
  ultimoLoginEm?: string | null
  bloqueadoAte?: string | null
  deveTrocarSenha: boolean
  criadoEm: string
  /** Celular do WhatsApp so com digitos (DDD + numero). Nulo = sem celular. */
  telefoneWhatsapp?: string | null
}

/** Perfil que quem esta logado pode conceder (GET /api/v1/usuarios/perfis). */
export interface PerfilOpcao {
  codigo: Papel
  nome: string
}

export interface CriarUsuarioRequest {
  nome: string
  email: string
  perfis: Papel[]
  fornecedorCnpj?: string
  secretariaId?: string
  /** So digitos. Omitido = sem celular. */
  telefoneWhatsapp?: string
}

/** PUT /api/v1/usuarios/{id}/contato: nulo remove o celular. */
export interface AlterarContatoRequest {
  telefoneWhatsapp: string | null
}

/** PUT /api/v1/usuarios/{id}/perfis: SUBSTITUI os perfis. O CNPJ so vale para (ou ao virar) terceirizada. */
export interface AlterarPerfisRequest {
  /** Necessaria ao dar SECRETARIO ou GESTOR_CONTRATO a quem ainda nao tem secretaria. */
  secretariaId?: string
  perfis: Papel[]
  fornecedorCnpj?: string
}

/** A senha provisoria so vem nesta resposta: o servidor guarda apenas o hash. */
export interface UsuarioCriado {
  usuario: UsuarioItem
  senhaTemporaria: string
}

export interface SenhaTemporaria {
  senhaTemporaria: string
}

export interface AlterarSenhaRequest {
  senhaAtual: string
  novaSenha: string
}

// ---------------------------------------------------------------------------------------------
// Processo eletronico (Pilar 3): GET /api/v1/processos/{id}/linha-do-tempo
// ---------------------------------------------------------------------------------------------
export interface ProcessoResumo {
  id: string
  numero: string
  tipo: string
  assunto: string
  prioridade: 'NORMAL' | 'VIP'
  statusAtual: string
  mesaAtual: string
  entrouNaMesaEm: string
  prazoFinal: string | null
}

/** Uma etapa CONCLUIDA: a mesa que o processo deixou. */
export interface EtapaProcesso {
  id: string
  status: string
  mesa: string
  acao: string
  atorId: string | null
  atorNome: string | null
  proximoStatus: string
  proximaMesa: string
  /** Quanto o processo ficou nesta mesa, em segundos. */
  tempoNaMesaSegundos: number
  despachadoEm: string
}

/** Onde o processo esta agora (a etapa pendente). */
export interface EtapaAtualProcesso {
  status: string
  mesa: string
  desde: string
  tempoDecorridoSegundos: number
  prazoFinal: string | null
  atrasado: boolean
}

export interface LinhaDoTempoResposta {
  processo: ProcessoResumo
  /** Cronologica: a mais antiga primeiro. */
  etapas: EtapaProcesso[]
  atual: EtapaAtualProcesso
}

// ---------------------------------------------------------------------------------------------
// Modo Despacho (Pilar 3, Fase B): GET /api/v1/despachos/fila
// ---------------------------------------------------------------------------------------------
export type NivelRisco = 'VERDE' | 'AMARELO' | 'VERMELHO'

export interface AchadoRisco {
  regra: string
  nivel: Exclude<NivelRisco, 'VERDE'>
  titulo: string
  detalhe: string
  fundamento: string
  metricas: Record<string, number | string>
}

export interface AvaliacaoRisco {
  nivel: NivelRisco
  achados: AchadoRisco[]
}

export interface AcaoDisponivel {
  acao: string
  proximoStatus: string
  habilitada: boolean
  motivoBloqueio: string | null
}

export interface ContratoResumo {
  id: string
  numero: string
  objeto: string
  fornecedor: string
  secretaria: string
}

export interface ItemDespacho {
  processoId: string
  numero: string
  tipo: string
  assunto: string
  prioridade: 'NORMAL' | 'VIP'
  statusAtual: string
  mesaAtual: string
  entrouNaMesaEm: string
  prazoFinal: string | null
  atrasado: boolean
  valor: number | null
  contrato: ContratoResumo | null
  risco: AvaliacaoRisco
  acoes: AcaoDisponivel[]
}

export interface FilaDespacho {
  /** Quantos aguardam o usuario no total (pode passar do tamanho da pagina). */
  total: number
  itens: ItemDespacho[]
}

// ---------------------------------------------------------------------------------------------
// Assinatura em lote (Pilar 3, Fase D): /api/v1/lotes-assinatura
// ---------------------------------------------------------------------------------------------
/** Motivos estaveis vindos do backend (LoteAssinaturaService). */
export type MotivoLote =
  | 'DOCUMENTO_ALTERADO'
  | 'RISCO_VERMELHO'
  | 'FORA_DA_FILA'
  | 'JA_EM_LOTE'
  | 'SEM_HASH'
  | 'NAO_ENCONTRADO'

export interface ItemLote {
  processoId: string
  numero: string
  versaoDocumento: number
  hashDocumento: string
  estado: 'PENDENTE' | 'ASSINADO' | 'FALHA'
  motivo: MotivoLote | string | null
}

export interface LoteAssinatura {
  id: string
  estado: 'AGUARDANDO_AUTORIZACAO' | 'AUTORIZADO' | 'CONCLUIDO' | 'CONCLUIDO_COM_FALHAS' | 'CANCELADO'
  criadoEm: string
  autorizadoEm: string | null
  totalItens: number
  itens: ItemLote[]
}

/** Processo recusado ANTES de o lote existir (422 LOTE_RECUSADO, em detalhes.itens). */
export interface ItemRecusadoLote {
  processoId: string
  numero: string
  motivo: MotivoLote | string
}

/* ===================== Contratos e comprovantes (GET /api/v1/contratos, /api/v1/comprovantes) ===================== */

export type StatusContrato = 'RASCUNHO' | 'VIGENTE' | 'SUSPENSO' | 'ENCERRADO' | 'RESCINDIDO'
export type NivelAlertaAditivo = 'NORMAL' | 'ATENCAO' | 'CRITICO' | 'ESGOTADO'
export type TipoAditivo = 'ACRESCIMO' | 'SUPRESSAO' | 'PRORROGACAO' | 'REEQUILIBRIO'
export type StatusAditivo = 'RASCUNHO' | 'VIGENTE' | 'CANCELADO'

/** Espelha ContratoDto.Resposta. Datas em yyyy-MM-dd; valores em reais (BigDecimal serializado como numero). */
export interface ContratoItem {
  id: string
  numero: string
  ano: number
  objeto: string
  modalidade: string
  tipoObjeto: string
  maoDeObraDedicada: boolean
  secretariaCodigo: string
  secretariaNome: string
  fornecedorCnpj: string
  fornecedorRazaoSocial: string
  valorInicial: number
  valorAtual: number
  acrescimoAcumulado: number
  limiteAcrescimoPct: number
  limiteAcrescimoValor: number
  saldoAcrescimo: number
  nivelAlertaAditivo: NivelAlertaAditivo
  vigenciaInicio: string
  vigenciaFimAtual: string
  vigenciaMaximaLegal: string
  /** Negativo quando a vigencia ja acabou sem encerramento. */
  diasParaVencimento: number
  status: StatusContrato
  gestorUsuario: string | null
  fiscalUsuario: string | null
  version: number
}

/** Espelha ContratoDto.AditivoResposta. */
export interface AditivoItem {
  id: string
  contratoId: string
  numeroAditivo: number
  tipo: TipoAditivo
  status: StatusAditivo
  valorVariacao: number | null
  novaVigenciaFim: string | null
  vigenciaFimAnterior: string | null
  dataAssinatura: string | null
  justificativa: string
  baseLegal: string | null
  contrato: ContratoItem
}

export type TipoComprovante = 'GFIP' | 'INSS' | 'FGTS'
export type StatusComprovante = 'PENDENTE' | 'ENVIADO' | 'VALIDADO' | 'REJEITADO'

/** Espelha ComprovanteDto.Resposta. `competencia` chega como yyyy-MM. */
export interface ComprovanteItem {
  id: string
  contratoId: string
  competencia: string
  tipo: TipoComprovante
  status: StatusComprovante
  numeroDocumento: string | null
  valorRecolhido: number | null
  qtdColaboradores: number | null
  arquivoNome: string | null
  arquivoHashSha256: string | null
  enviadoEm: string | null
  enviadoPor: string | null
  validadoEm: string | null
  validadoPor: string | null
  motivoRejeicao: string | null
}

/** Espelha ComprovanteDto.Liberacao: a nota da competencia pode seguir para liquidacao? */
export interface LiberacaoPagamento {
  contratoId: string
  competencia: string
  pagamentoLiberado: boolean
  modo: 'ALERTA' | 'BLOQUEIO'
  pendentes: TipoComprovante[]
  motivo: string
}

// ---------------------------------------------------------------- modulos fiscais (/api/v1/fiscal/...)
/** Valores em reais; `competencia` e o primeiro dia do mes (yyyy-MM-dd). Dados agregados, nada nominal. */
export interface ReceitaPorFonte {
  fonte: string
  previsaoAnual: number
  metaMes: number
  arrecadadoMes: number
  acumulado: number
  acumuladoAnoAnterior: number
  /** Lancado (cobrado) no mes; nulo = nao informado. */
  lancadoMes?: number | null
  /** (lancado - arrecadado) / lancado, em %; nulo sem lancamento. */
  inadimplenciaPct?: number | null
}

/** `vinculado`: so pode ser gasto na finalidade (saude, educacao, convenio). */
export interface SaldoCaixa {
  origem: string
  vinculado: boolean
  saldo: number
}

/** GET /api/v1/fiscal/arrecadacao */
export interface ArrecadacaoResposta {
  competencia: string
  receitas: ReceitaPorFonte[]
  caixa: SaldoCaixa[]
  obrigacoesAPagar: number
  /** Soma das fontes com lancamento informado; nulo quando nenhuma tem. */
  lancadoVsArrecadado?: LancadoVsArrecadado | null
}

export interface LancadoVsArrecadado {
  lancado: number
  arrecadado: number
  naoArrecadado: number
  inadimplenciaPct: number | null
}

export type FaixaAtraso = 'ATE_90_DIAS' | '91_A_180_DIAS' | '181_A_365_DIAS' | 'ACIMA_365_DIAS'

/** Uma fatia da divida ativa (tributo, faixa ou bairro). `chave` e o nome da fatia. */
export interface DividaFatia {
  chave: string
  inscricoes: number
  saldoAberto: number
  recuperado: number
  participacaoPct: number
  recuperacaoPct: number
}

export interface DividaCelula {
  tributo: string
  faixa: FaixaAtraso
  saldoAberto: number
}

/** GET /api/v1/fiscal/divida-ativa (404 = municipio sem carga). Agregado: nada nominal. */
export interface DividaAtivaResposta {
  competencia: string
  inscricoes: number
  saldoAberto: number
  recuperado: number
  /** recuperado / (saldo em aberto + recuperado), em % */
  taxaRecuperacaoPct: number
  /** quanto os 3 maiores bairros pesam no saldo, em % */
  concentracaoTop3Pct: number
  /** parte do saldo com mais de 1 ano de atraso, em % */
  acima365Pct: number
  porTributo: DividaFatia[]
  porFaixa: DividaFatia[]
  porBairro: DividaFatia[]
  matriz: DividaCelula[]
}

export interface ExecucaoSecretaria {
  secretaria: string
  dotacaoAtualizada: number
  empenhado: number
  liquidado: number
  pago: number
}

export interface MinimoConstitucional {
  area: string
  fundamento: string
  minimoPct: number
  aplicadoPct: number
}

/** GET /api/v1/fiscal/execucao-orcamentaria */
export interface ExecucaoResposta {
  competencia: string
  secretarias: ExecucaoSecretaria[]
  minimos: MinimoConstitucional[]
}

export interface FolhaSecretaria {
  secretaria: string
  servidores: number
  bruto: number
  encargos: number
  liquido: number
  brutoMesAnterior: number
}

export interface FolhaVinculo {
  vinculo: string
  servidores: number
  bruto: number
}

/** Despesa de pessoal / RCL da apuracao da LRF. Os tres limites ja estao em % DA RCL (54, 48,6, 51,3). */
export interface PessoalSobreRcl {
  competenciaLrf: string
  percentual: number
  limitePct: number
  alertaPct: number
  prudencialPct: number
}

/** GET /api/v1/fiscal/folha-de-pagamento. `pessoal` e nulo enquanto o municipio nao tem apuracao da LRF. */
export interface FolhaResposta {
  competencia: string
  secretarias: FolhaSecretaria[]
  vinculos: FolhaVinculo[]
  pessoal: PessoalSobreRcl | null
}

/** Modulos que aceitam carga por planilha (espelha ModuloCarga do backend). */
export type ModuloCarga = 'FOLHA' | 'EXECUCAO' | 'ARRECADACAO' | 'CAIXA' | 'MINIMOS' | 'DIVIDA_ATIVA'

export interface ErroImportacao {
  linha: number
  mensagem: string
}

/** POST /api/v1/importacao/carga. As linhas validas entram mesmo que outras tenham erro. */
export interface ResultadoImportacao {
  cargaId: string
  modulo: ModuloCarga
  competencia: string
  totalLinhas: number
  importadas: number
  comErro: number
  erros: ErroImportacao[]
  errosTruncados: boolean
}

/** GET /api/v1/importacao/cargas (historico). */
export interface CargaImportacao {
  id: string
  modulo: ModuloCarga
  competencia: string
  secretaria: string | null
  arquivoNome: string
  totalLinhas: number
  importadas: number
  comErro: number
  usuario: string
  criadoEm: string
}

/** GET /api/v1/secretarias */
export interface SecretariaItem {
  id: string
  codigo: string
  nome: string
  ativo: boolean
}

// ---- Termometro fiscal (GET /api/v1/executivo/projecao-fiscal) ----
export type RiscoFiscal = 'SEGURO' | 'ATENCAO' | 'CRITICO'

export interface CruzamentoLimite {
  limiarPct: number
  /** 0 = ja cruzou; null = nao cruza no horizonte de 24 meses. */
  meses: number | null
  previsto: string | null
}

export interface ProjecaoPessoal {
  competencia: string
  percentualAtual: number
  /** p.p. por mes (regressao das ultimas apuracoes); null com menos de 2 apuracoes. */
  tendenciaPpMes: number | null
  mesesAnalisados: number
  nivelAtual: 'OK' | 'ALERTA' | 'PRUDENCIAL' | 'EXCEDIDO'
  prudencial: CruzamentoLimite
  legal: CruzamentoLimite
  percentualEm6Meses: number | null
  risco: RiscoFiscal
  mensagem: string
}

export interface ProjecaoMinimo {
  area: string
  fundamento: string
  minimoPct: number
  aplicadoPct: number
  faltaPp: number
  /** Estimativa sobre a soma das previsoes anuais de receita; null sem receitas carregadas. */
  valorAAplicar: number | null
  valorPorMes: number | null
  mesesRestantes: number
  situacao: 'CUMPRIDO' | 'MARGEM_CURTA' | 'A_CUMPRIR'
  risco: RiscoFiscal
  mensagem: string
}

export interface ProjecaoFiscal {
  referencia: string
  /** Nulo enquanto o municipio nao tem apuracao da LRF. */
  pessoal: ProjecaoPessoal | null
  /** Vazio para quem atua so numa secretaria (os minimos sao do municipio). */
  minimos: ProjecaoMinimo[]
  baseEstimada: boolean
}

// ---- Radar de contratos (GET /api/v1/contratos/radar) ----
export type PrioridadeRadar = 'CRITICA' | 'ALTA' | 'MEDIA'
export type FaixaVencimento = 'VENCIDO' | 'ATE_30' | 'ATE_60' | 'ATE_90'

export interface RadarItem {
  id: string
  numero: string
  ano: number
  objeto: string
  secretariaNome: string
  fornecedor: string
  valorAtual: number
  vigenciaFim: string
  diasParaVencer: number
  faixa: FaixaVencimento | null
  nivelAditivo: 'NORMAL' | 'ATENCAO' | 'CRITICO' | 'ESGOTADO'
  usoLimiteAditivoPct: number
  limiteAcrescimoPct: number
  semFiscal: boolean
  prioridade: PrioridadeRadar
  motivos: string[]
  /** Processo mais recente ligado ao contrato (abre no Modo Despacho); nulo se ainda nao ha. */
  processoId: string | null
}

export interface RadarResumo {
  vencidos: number
  ate30Dias: number
  ate60Dias: number
  ate90Dias: number
  aditivosNoLimite: number
  semFiscal: number
  total: number
}

export interface RadarContratos {
  referencia: string
  resumo: RadarResumo
  itens: RadarItem[]
  truncado: boolean
}

// ---- Ciclo de compras (GET/POST /api/v1/licitacoes) ----
export type EtapaLicitacao = 'DFD' | 'ETP' | 'TERMO_REFERENCIA' | 'PARECER_JURIDICO' | 'EDITAL' | 'JULGAMENTO' | 'HOMOLOGACAO'
export type SituacaoLicitacao = 'EM_ANDAMENTO' | 'CONCLUIDA' | 'CANCELADA'

export interface LicitacaoEtapaResumo {
  etapa: EtapaLicitacao
  rotulo: string
  descricao: string
  emAndamento: number
  travadas: number
  /** Dias, so de passagens ja encerradas; null sem historico. */
  tempoMedioDias: number | null
  amostras: number
  /** Acima disto a compra e considerada travada nesta etapa. */
  limiteDias: number
}

export interface LicitacaoItem {
  id: string
  numero: string
  objeto: string
  modalidade: string
  etapa: EtapaLicitacao
  etapaRotulo: string
  situacao: SituacaoLicitacao
  valorEstimado: number
  valorHomologado: number | null
  secretariaId: string | null
  secretariaNome: string | null
  processoId: string | null
  contratoId: string | null
  abertaEm: string
  diasNaEtapa: number | null
  travada: boolean
  mensagem: string
}

export interface LicitacaoResumo {
  emAndamento: number
  concluidas: number
  travadas: number
  valorEmAndamento: number
  cicloMedioDias: number | null
}

export interface LicitacoesPainel {
  referencia: string
  resumo: LicitacaoResumo
  etapas: LicitacaoEtapaResumo[]
  gargalos: string[]
  itens: LicitacaoItem[]
  truncado: boolean
}

// ---- Simulador de cenarios (POST /api/v1/simulador/cenario) ----
export type NivelLrfApi = 'OK' | 'ALERTA' | 'PRUDENCIAL' | 'EXCEDIDO'

export interface PremissasSimulador {
  reajusteSalarialPct: number
  novosServidores: number
  salarioMedioNovos: number
  quedaArrecadacaoPct: number
  mesesDeEfeito: number
  horizonteMeses: number
}

export interface SimuladorPessoal {
  percentualBase: number
  nivelBase: NivelLrfApi
  percentualCenario: number
  nivelCenario: NivelLrfApi
  variacaoPp: number
  limitePct: number
  alertaPct: number
  prudencialPct: number
  despesaBase: number
  despesaCenario: number
  rclBase: number
  rclCenario: number
  impactoReajuste: number
  custoNovosServidores: number
  folgaBase: number
  folgaCenario: number
  reajusteMaximoPrudencialPct: number | null
  reajusteMaximoLegalPct: number | null
  risco: RiscoFiscal
  mensagem: string
}

export interface SimuladorMinimo {
  area: string
  aplicadoAntesPct: number
  aplicadoDepoisPct: number
  depois: ProjecaoMinimo
  piorou: boolean
}

export interface SimuladorCaixa {
  disponibilidadeAtual: number
  perdaReceitaMensal: number
  custoAdicionalMensal: number
  impactoMensal: number
  serie: { mes: number; base: number; cenario: number }[]
  mesDeRuptura: number | null
  risco: RiscoFiscal
  mensagem: string
}

export interface SimuladorResultado {
  simulado: true
  geradoEm: string
  premissas: PremissasSimulador
  competenciaLrf: string
  pessoal: SimuladorPessoal
  minimos: SimuladorMinimo[]
  baseDosMinimosEstimada: boolean
  caixa: SimuladorCaixa
  veredito: RiscoFiscal
  alertas: string[]
  pressupostos: string[]
}

export interface CenarioSalvo {
  id: string
  nome: string
  criadoEm: string
  criadoPor: string | null
  premissas: PremissasSimulador
  resumo: { percentualBase: number; percentualCenario: number; nivelCenario: NivelLrfApi; veredito: RiscoFiscal; alertas: string[] }
}

/** Anexo de processo (metadados; o conteudo sai pelo download autenticado). */
export interface AnexoProcesso {
  id: string
  processoId: string
  nomeArquivo: string
  contentType: string
  tamanhoBytes: number
  hashSha256: string
  enviadoPor: string | null
  criadoEm: string
  visualizavel: boolean
}

/** Evento da trilha de auditoria do processo (categoria escolhe o icone na tela). */
export interface EventoAuditoria {
  id: string
  acao: string
  categoria: 'DESPACHO' | 'ASSINATURA' | 'ANEXO' | 'DOSSIE' | 'OUTRO'
  descricao: string
  usuarioEmail: string | null
  detalhe: string | null
  dataHora: string
}

/** Folha por servidor (restrita: Prefeito e Controle Interno). CPF sempre mascarado. */
export interface FolhaServidorItem {
  id: string
  matricula: string
  nome: string
  cpfMascarado: string
  secretaria: string
  vinculo: string
  cargo: string | null
  bruto: number
  encargosPatronais: number
  deducoes: number
  liquido: number
}

export interface FolhaServidorRubrica {
  tipo: 'PROVENTO' | 'GRATIFICACAO' | 'DEDUCAO' | 'ENCARGO'
  codigo: string | null
  descricao: string
  valor: number
}

export interface FolhaServidorDetalhe extends Omit<FolhaServidorItem, 'id'> {
  id: string
  competencia: string
  rubricas: FolhaServidorRubrica[]
}

export interface FolhaServidorPagina {
  conteudo: FolhaServidorItem[]
  pagina: number
  tamanho: number
  total: number
  totalPaginas: number
}

/** Almoxarifado: item com saldo calculado pelo backend (soma das movimentacoes). */
export interface ItemAlmoxarifado {
  id: string
  codigo: string
  descricao: string
  unidade: string
  categoria: string | null
  estoqueMinimo: number
  saldo: number
  ativo: boolean
  abaixoDoMinimo: boolean
}

export interface MovimentoAlmoxarifado {
  id: string
  tipo: 'ENTRADA' | 'SAIDA'
  quantidade: number
  saldoApos: number
  secretariaId: string | null
  secretaria: string | null
  documento: string | null
  observacao: string | null
  ator: string
  criadoEm: string
}

/** Patrimonio: bem tombado. Localizacao e situacao mudam so por movimentacao. */
export interface BemPatrimonial {
  id: string
  tombamento: string
  descricao: string
  categoria: string | null
  valorAquisicao: number
  dataAquisicao: string
  secretariaId: string
  secretaria: string
  localFisico: string | null
  situacao: 'EM_USO' | 'BAIXADO'
}

export interface MovimentoPatrimonial {
  id: string
  tipo: 'TRANSFERENCIA' | 'BAIXA'
  deSecretariaId: string
  deSecretaria: string
  paraSecretariaId: string | null
  paraSecretaria: string | null
  motivo: string
  ator: string
  criadoEm: string
}
