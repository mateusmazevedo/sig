import { describe, expect, it } from 'vitest'
import type { EventoAuditoria } from '@/types/api'
import { agruparPorDia, ICONE_AUDITORIA } from './auditoria'

const ev = (id: string, dataHora: string): EventoAuditoria => ({ id, acao: 'DESPACHO', categoria: 'DESPACHO', descricao: 'Despacho', usuarioEmail: null, detalhe: null, dataHora })

describe('auditoria', () => {
  it('agrupa por dia mantendo a ordem', () => {
    const g = agruparPorDia([ev('1', '2026-12-01T12:00:00'), ev('2', '2026-12-01T15:00:00'), ev('3', '2026-12-02T09:00:00')])
    expect(g.map((x) => x.eventos.map((e) => e.id))).toEqual([['1', '2'], ['3']])
  })
  it('lista vazia nao gera grupos', () => expect(agruparPorDia([])).toEqual([]))
  it('toda categoria tem icone', () => expect(Object.values(ICONE_AUDITORIA).every((d) => d.length > 5)).toBe(true))
})
