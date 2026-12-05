/**
 * "2 dias e 4 horas", "5 horas e 20 minutos", "35 minutos": as DUAS maiores unidades que sobram,
 * no plural certo. Menos de um minuto vira "menos de 1 minuto".
 */
export function formatarDuracao(segundos: number): string {
  const total = Math.max(0, Math.floor(segundos))
  if (total < 60) return 'menos de 1 minuto'
  const dias = Math.floor(total / 86400)
  const horas = Math.floor((total % 86400) / 3600)
  const minutos = Math.floor((total % 3600) / 60)

  const un = (n: number, um: string, varios: string) => `${n} ${n === 1 ? um : varios}`
  const partes: string[] = []
  if (dias > 0) {
    partes.push(un(dias, 'dia', 'dias'))
    if (horas > 0) partes.push(un(horas, 'hora', 'horas'))
  } else if (horas > 0) {
    partes.push(un(horas, 'hora', 'horas'))
    if (minutos > 0) partes.push(un(minutos, 'minuto', 'minutos'))
  } else {
    partes.push(un(minutos, 'minuto', 'minutos'))
  }
  return partes.join(' e ')
}

const ROTULOS: Record<string, string> = {
  // status do fluxo de aditivo
  ELABORACAO: 'Elaboração',
  PARECER_JURIDICO: 'Parecer jurídico',
  ANALISE_CONTROLE_INTERNO: 'Análise do controle interno',
  AGUARDANDO_DECISAO_EXECUTIVA: 'Aguardando decisão do Prefeito',
  AGUARDANDO_ASSINATURA: 'Aguardando assinatura',
  ASSINADO: 'Assinado',
  PUBLICADO: 'Publicado',
  // mesas
  GESTAO_CONTRATOS: 'Gestão de contratos',
  PROCURADORIA: 'Procuradoria',
  CONTROLE_INTERNO: 'Controle interno',
  GABINETE: 'Gabinete',
  SISTEMA: 'Sistema',
  // acoes
  ENVIAR: 'Enviou',
  EMITIR_PARECER: 'Emitiu o parecer',
  CONCLUIR_ANALISE: 'Concluiu a análise',
  ENFILEIRAR: 'Enfileirou para assinatura',
  DEVOLVER: 'Devolveu',
  ASSINAR: 'Assinou',
  PUBLICAR: 'Publicou',
}

/** Codigo do fluxo -> texto para gente. Codigo desconhecido: "ALGO_ASSIM" vira "Algo assim". */
export function rotuloFluxo(codigo: string): string {
  const conhecido = ROTULOS[codigo]
  if (conhecido) return conhecido
  const texto = codigo.toLowerCase().replace(/_/g, ' ')
  return texto.charAt(0).toUpperCase() + texto.slice(1)
}
