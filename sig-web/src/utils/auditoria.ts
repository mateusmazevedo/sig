import type { EventoAuditoria } from '@/types/api'

/** Caminhos SVG (viewBox 20) por categoria: clipe, pena, arquivo, seta. */
export const ICONE_AUDITORIA: Record<EventoAuditoria['categoria'], string> = {
  ANEXO: 'M15.5 9.5l-5.8 5.8a3.5 3.5 0 0 1-5-5l6.4-6.4a2.4 2.4 0 0 1 3.4 3.4l-6.4 6.4a1.2 1.2 0 0 1-1.7-1.7l5.8-5.8',
  ASSINATURA: 'M3 16l1-4 8-8 3 3-8 8zM11 5l3 3M3 18h14',
  DOSSIE: 'M5 2h7l4 4v12H5zM12 2v4h4M8 10h5M8 13h5',
  DESPACHO: 'M3 10h13M11 5l5 5-5 5',
  OUTRO: 'M10 5v5l3 2M10 2a8 8 0 1 0 0 16 8 8 0 0 0 0-16z',
}

/** Rotulo da categoria no cabecalho de cada evento. */
export const ROTULO_AUDITORIA: Record<EventoAuditoria['categoria'], string> = {
  ANEXO: 'Anexo',
  ASSINATURA: 'Assinatura',
  DOSSIE: 'Dossiê',
  DESPACHO: 'Despacho',
  OUTRO: 'Evento',
}

/** Agrupa os eventos por dia (chave AAAA-MM-DD no fuso do navegador), mantendo a ordem cronologica. */
export function agruparPorDia(eventos: EventoAuditoria[]): { dia: string; eventos: EventoAuditoria[] }[] {
  const grupos: { dia: string; eventos: EventoAuditoria[] }[] = []
  for (const e of eventos) {
    const d = new Date(e.dataHora)
    const dia = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
    const g = grupos[grupos.length - 1]
    if (g && g.dia === dia) g.eventos.push(e)
    else grupos.push({ dia, eventos: [e] })
  }
  return grupos
}
