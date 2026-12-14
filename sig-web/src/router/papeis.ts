import type { Papel } from '@/types/api'

/** Quem tem o painel do gestor (tela inicial). */
export const PAPEIS_GESTAO: Papel[] = ['PREFEITO', 'SECRETARIO']

/** Quem despacha processos (Modo Despacho e detalhe do processo). */
export const PAPEIS_DESPACHO: Papel[] = [
  'PREFEITO',
  'SECRETARIO',
  'GESTOR_CONTRATO',
  'FISCAL',
  'CONTROLE_INTERNO',
  'ADMIN_LOCAL',
  'MASTER',
]

/** Quem administra o municipio (gestao de acessos). */
export const PAPEIS_ADMIN: Papel[] = ['ADMIN_LOCAL', 'PREFEITO', 'MASTER']

/** Modulos fiscais e financeiros (arrecadacao, execucao orcamentaria, folha): gestao e quem fiscaliza o dinheiro. */
export const PAPEIS_FISCAL: Papel[] = ['PREFEITO', 'SECRETARIO', 'CONTROLE_INTERNO', 'FINANCEIRO']

/** Almoxarifado: ler (todos da gestao e financas) e operar (entrada e saida). */
export const PAPEIS_ALMOX_LER: Papel[] = ['PREFEITO', 'SECRETARIO', 'GESTOR_CONTRATO', 'FINANCEIRO', 'CONTROLE_INTERNO', 'ADMIN_LOCAL', 'MASTER']
export const PAPEIS_ALMOX_OPERAR: Papel[] = ['GESTOR_CONTRATO', 'FINANCEIRO', 'ADMIN_LOCAL', 'MASTER']

/** Patrimonio: ler igual ao almoxarifado; cadastrar, transferir e baixar so financas e administracao. */
export const PAPEIS_PATRIMONIO_OPERAR: Papel[] = ['FINANCEIRO', 'ADMIN_LOCAL', 'MASTER']

/** Folha por servidor (salario nominal): restrita. Dado pessoal, so Prefeito e Controle Interno (e o master). */
export const PAPEIS_FOLHA_SERVIDOR: Papel[] = ['PREFEITO', 'CONTROLE_INTERNO', 'MASTER']

/** Arrecadacao e do municipio inteiro: o secretario (restrito a sua secretaria) nao a enxerga. */
export const PAPEIS_ARRECADACAO: Papel[] = ['PREFEITO', 'CONTROLE_INTERNO', 'FINANCEIRO']

/** Carga de planilhas (espelha o ImportacaoController). */
export const PAPEIS_IMPORTACAO: Papel[] = ['PREFEITO', 'FINANCEIRO', 'SECRETARIO']

/** Quem consulta contratos e aditivos (espelha a leitura do ContratoController). */
export const PAPEIS_CONTRATOS: Papel[] = ['PREFEITO', 'SECRETARIO', 'GESTOR_CONTRATO', 'FISCAL', 'CONTROLE_INTERNO']

/** Quem trabalha com comprovantes: gestao (abre a competencia), fiscal (valida) e financeiro/controle (liquidacao). */
export const PAPEIS_COMPROVANTES: Papel[] = ['GESTOR_CONTRATO', 'FISCAL', 'CONTROLE_INTERNO', 'FINANCEIRO']

/** Ciclo de compras (espelha a leitura do LicitacaoController). */
export const PAPEIS_LICITACOES: Papel[] = ['PREFEITO', 'SECRETARIO', 'GESTOR_CONTRATO', 'CONTROLE_INTERNO', 'FINANCEIRO']

/** Simulador de cenarios (espelha o SimuladorController). */
export const PAPEIS_SIMULADOR: Papel[] = ['PREFEITO', 'FINANCEIRO', 'CONTROLE_INTERNO']
