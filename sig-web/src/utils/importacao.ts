import { ApiError } from '@/services/api'
import type { ModuloCarga, ResultadoImportacao } from '@/types/api'

export const EXTENSOES_ACEITAS = ['.xlsx', '.csv'] as const
export const TAMANHO_MAXIMO_MB = 10

export const MODULOS_CARGA: { valor: ModuloCarga; rotulo: string; colunas: string[]; opcionais: string[] }[] = [
  { valor: 'FOLHA', rotulo: 'Folha de pagamento', colunas: ['secretaria', 'servidores', 'bruto', 'encargos', 'liquido'], opcionais: ['bruto_mes_anterior'] },
  { valor: 'EXECUCAO', rotulo: 'Execução orçamentária', colunas: ['secretaria', 'dotacao_atualizada', 'empenhado', 'liquidado', 'pago'], opcionais: [] },
  { valor: 'ARRECADACAO', rotulo: 'Arrecadação (receitas)', colunas: ['fonte', 'previsao_anual', 'meta_mes', 'arrecadado_mes', 'acumulado'], opcionais: ['acumulado_ano_anterior', 'lancado_mes'] },
  { valor: 'CAIXA', rotulo: 'Caixa (saldos e obrigações)', colunas: ['origem', 'vinculado', 'saldo'], opcionais: ['obrigacoes_a_pagar'] },
  { valor: 'MINIMOS', rotulo: 'Mínimos constitucionais', colunas: ['area', 'fundamento', 'minimo_pct', 'aplicado_pct'], opcionais: [] },
  { valor: 'DIVIDA_ATIVA', rotulo: 'Dívida ativa (por tributo, faixa e bairro)', colunas: ['tributo', 'faixa_atraso', 'bairro', 'qtd_inscricoes', 'saldo_aberto'], opcionais: ['recuperado'] },
]

/** Cargas do municipio inteiro: nao existem para quem atua so numa secretaria. */
export const MODULOS_DO_MUNICIPIO: ModuloCarga[] = ['ARRECADACAO', 'CAIXA', 'MINIMOS', 'DIVIDA_ATIVA']

/** null = arquivo aceito; senao, o motivo (mostrado antes de enviar). */
export function validarArquivo(nome: string, tamanhoBytes: number): string | null {
  const minusculo = nome.toLowerCase()
  if (!EXTENSOES_ACEITAS.some((e) => minusculo.endsWith(e))) return 'Envie uma planilha .xlsx ou .csv.'
  if (tamanhoBytes <= 0) return 'O arquivo está vazio.'
  if (tamanhoBytes > TAMANHO_MAXIMO_MB * 1024 * 1024) return `O arquivo passa de ${TAMANHO_MAXIMO_MB} MB.`
  return null
}

const plural = (n: number, um: string, varios: string) => `${n.toLocaleString('pt-BR')} ${n === 1 ? um : varios}`

/** "500 linhas importadas com sucesso, 2 erros". */
export function resumoDaCarga(r: Pick<ResultadoImportacao, 'importadas' | 'comErro'>): string {
  const ok = `${plural(r.importadas, 'linha importada', 'linhas importadas')} com sucesso`
  return r.comErro > 0 ? `${ok}, ${plural(r.comErro, 'erro', 'erros')}` : ok
}

/** Mensagem ao usuario quando a carga inteira e recusada (nada foi gravado). */
export function mensagemDeFalhaDaCarga(e: unknown): string {
  if (e instanceof ApiError) {
    if (e.status === 403) return 'A planilha tem dados de outra secretaria ou você não tem permissão para esta carga. Nada foi importado.'
    if (e.status === 413) return `O arquivo passa de ${TAMANHO_MAXIMO_MB} MB.`
    if (e.status === 0) return 'Sem conexão com o servidor. Verifique sua internet e tente novamente.'
    if (e.status === 400 || e.status === 422) return e.message || 'A planilha não pôde ser lida. Confira as colunas e o formato.'
  }
  return 'Não foi possível importar a planilha. Tente novamente em instantes.'
}
