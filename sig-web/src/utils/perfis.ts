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
    selo: 'bg-indigo-50 dark:bg-indigo-500/10 text-indigo-700 dark:text-indigo-300 ring-indigo-200 dark:ring-indigo-500/30',
    ponto: 'bg-indigo-500',
    selecionado: 'bg-indigo-600 text-white ring-indigo-600',
  },
  SECRETARIO: {
    rotulo: 'Secretário(a)',
    descricao: 'Acompanha a própria secretaria',
    selo: 'bg-violet-50 dark:bg-violet-500/10 text-violet-700 dark:text-violet-300 ring-violet-200 dark:ring-violet-500/30',
    ponto: 'bg-violet-500',
    selecionado: 'bg-violet-600 text-white ring-violet-600',
  },
  GESTOR_CONTRATO: {
    rotulo: 'Gestor de contrato',
    descricao: 'Cadastra contratos e aditivos',
    selo: 'bg-sky-50 dark:bg-sky-500/10 text-sky-700 dark:text-sky-300 ring-sky-200 dark:ring-sky-500/30',
    ponto: 'bg-sky-500',
    selecionado: 'bg-sky-600 text-white ring-sky-600',
  },
  FISCAL: {
    rotulo: 'Fiscal de contrato',
    descricao: 'Valida os comprovantes das terceirizadas',
    selo: 'bg-teal-50 dark:bg-teal-500/10 text-teal-700 dark:text-teal-300 ring-teal-200 dark:ring-teal-500/30',
    ponto: 'bg-teal-500',
    selecionado: 'bg-teal-600 text-white ring-teal-600',
  },
  CONTROLE_INTERNO: {
    rotulo: 'Controle interno',
    descricao: 'Auditoria e conformidade',
    selo: 'bg-amber-50 dark:bg-amber-500/10 text-amber-800 dark:text-amber-300 ring-amber-200 dark:ring-amber-500/30',
    ponto: 'bg-amber-500',
    selecionado: 'bg-amber-600 text-white ring-amber-600',
  },
  FINANCEIRO: {
    rotulo: 'Financeiro',
    descricao: 'Liquidação e pagamento de notas',
    selo: 'bg-emerald-50 dark:bg-emerald-500/10 text-emerald-700 dark:text-emerald-300 ring-emerald-200 dark:ring-emerald-500/30',
    ponto: 'bg-emerald-500',
    selecionado: 'bg-emerald-600 text-white ring-emerald-600',
  },
  TERCEIRIZADA: {
    rotulo: 'Empresa terceirizada',
    descricao: 'Envia comprovantes (exige CNPJ; perfil exclusivo)',
    selo: 'bg-orange-50 dark:bg-orange-500/10 text-orange-800 dark:text-orange-300 ring-orange-200 dark:ring-orange-500/30',
    ponto: 'bg-orange-500',
    selecionado: 'bg-orange-600 text-white ring-orange-600',
  },
  ADMIN_LOCAL: {
    rotulo: 'Administrador local',
    descricao: 'Gerencia os acessos do município',
    selo: 'bg-rose-50 dark:bg-rose-500/10 text-rose-700 dark:text-rose-300 ring-rose-200 dark:ring-rose-500/30',
    ponto: 'bg-rose-500',
    selecionado: 'bg-rose-600 text-white ring-rose-600',
  },
  MASTER: {
    rotulo: 'Master',
    descricao: 'Equipe da plataforma',
    selo: 'bg-slate-900 text-white ring-slate-900 dark:bg-slate-100 dark:text-slate-900 dark:ring-slate-100',
    ponto: 'bg-slate-400',
    selecionado: 'bg-slate-900 text-white ring-slate-900',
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
