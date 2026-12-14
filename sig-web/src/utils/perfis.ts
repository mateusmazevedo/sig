import type { Papel } from '@/types/api'

export interface InfoPerfil {
  rotulo: string
  descricao: string
  /** Selo de leitura (tabela): fundo suave + texto + anel. Classes literais: o Tailwind so gera o que le inteiro. */
  selo: string
  /** Pontinho colorido do perfil. */
  ponto: string
  /** Chip selecionado (formulario). */
  selecionado: string
}

export const PERFIL_INFO: Record<Papel, InfoPerfil> = {
  PREFEITO: {
    rotulo: 'Prefeito(a)',
    descricao: 'Painel executivo e visão geral do município',
    selo: 'text-slate-700 dark:text-slate-300',
    ponto: 'bg-slate-500 dark:bg-slate-400',
    selecionado: 'bg-slate-900 text-white ring-slate-900 dark:bg-slate-100 dark:text-slate-900 dark:ring-slate-100',
  },
  SECRETARIO: {
    rotulo: 'Secretário(a)',
    descricao: 'Acompanha a própria secretaria',
    selo: 'text-slate-700 dark:text-slate-300',
    ponto: 'bg-slate-500 dark:bg-slate-400',
    selecionado: 'bg-slate-900 text-white ring-slate-900 dark:bg-slate-100 dark:text-slate-900 dark:ring-slate-100',
  },
  GESTOR_CONTRATO: {
    rotulo: 'Gestor de contrato',
    descricao: 'Cadastra contratos e aditivos',
    selo: 'text-slate-700 dark:text-slate-300',
    ponto: 'bg-slate-500 dark:bg-slate-400',
    selecionado: 'bg-slate-900 text-white ring-slate-900 dark:bg-slate-100 dark:text-slate-900 dark:ring-slate-100',
  },
  FISCAL: {
    rotulo: 'Fiscal de contrato',
    descricao: 'Valida os comprovantes das terceirizadas',
    selo: 'text-slate-700 dark:text-slate-300',
    ponto: 'bg-slate-500 dark:bg-slate-400',
    selecionado: 'bg-slate-900 text-white ring-slate-900 dark:bg-slate-100 dark:text-slate-900 dark:ring-slate-100',
  },
  CONTROLE_INTERNO: {
    rotulo: 'Controle interno',
    descricao: 'Auditoria e conformidade',
    selo: 'text-slate-700 dark:text-slate-300',
    ponto: 'bg-slate-500 dark:bg-slate-400',
    selecionado: 'bg-slate-900 text-white ring-slate-900 dark:bg-slate-100 dark:text-slate-900 dark:ring-slate-100',
  },
  FINANCEIRO: {
    rotulo: 'Financeiro',
    descricao: 'Liquidação e pagamento de notas',
    selo: 'text-slate-700 dark:text-slate-300',
    ponto: 'bg-slate-500 dark:bg-slate-400',
    selecionado: 'bg-slate-900 text-white ring-slate-900 dark:bg-slate-100 dark:text-slate-900 dark:ring-slate-100',
  },
  TERCEIRIZADA: {
    rotulo: 'Empresa terceirizada',
    descricao: 'Envia comprovantes (exige CNPJ; perfil exclusivo)',
    selo: 'text-slate-700 dark:text-slate-300',
    ponto: 'bg-slate-500 dark:bg-slate-400',
    selecionado: 'bg-slate-900 text-white ring-slate-900 dark:bg-slate-100 dark:text-slate-900 dark:ring-slate-100',
  },
  ADMIN_LOCAL: {
    rotulo: 'Administrador local',
    descricao: 'Gerencia os acessos do município',
    selo: 'text-slate-700 dark:text-slate-300',
    ponto: 'bg-slate-500 dark:bg-slate-400',
    selecionado: 'bg-slate-900 text-white ring-slate-900 dark:bg-slate-100 dark:text-slate-900 dark:ring-slate-100',
  },
  MASTER: {
    rotulo: 'Master',
    descricao: 'Equipe da plataforma',
    selo: 'text-slate-700 dark:text-slate-300',
    ponto: 'bg-slate-500 dark:bg-slate-400',
    selecionado: 'bg-slate-900 text-white ring-slate-900 dark:bg-slate-100 dark:text-slate-900 dark:ring-slate-100',
  },
}

/** Ordem estavel de exibicao dos chips. */
export const ORDEM_PERFIS: Papel[] = [
  'PREFEITO', 'SECRETARIO', 'GESTOR_CONTRATO', 'FISCAL', 'CONTROLE_INTERNO',
  'FINANCEIRO', 'TERCEIRIZADA', 'ADMIN_LOCAL', 'MASTER',
]

export const rotuloDoPerfil = (p: Papel) => PERFIL_INFO[p]?.rotulo ?? p

/** Perfis que dao acesso administrativo: quem os tem nao pode removê-los de si mesmo (a API tambem recusa). */
export const PRIVILEGIOS_ADMIN: Papel[] = ['ADMIN_LOCAL', 'MASTER']

/**
 * Marca ou desmarca um perfil numa selecao. TERCEIRIZADA e exclusivo: escolhe-lo limpa os demais, e
 * escolher qualquer outro o tira (mesma regra do backend).
 */
export function alternarPerfil(selecionados: Papel[], codigo: Papel): Papel[] {
  if (codigo === 'TERCEIRIZADA') return selecionados.includes(codigo) ? [] : [codigo]
  const sem = selecionados.filter((p) => p !== 'TERCEIRIZADA')
  return sem.includes(codigo) ? sem.filter((p) => p !== codigo) : [...sem, codigo]
}

/** Mesmo conjunto de perfis, independentemente da ordem. */
export const mesmosPerfis = (a: Papel[], b: Papel[]) => a.length === b.length && a.every((p) => b.includes(p))
