import { describe, expect, it } from 'vitest'
import type { LicitacaoItem } from '@/types/api'
import { agruparPorEtapa, ETAPAS_ORDEM, formatarDias, rotuloModalidade } from './licitacao'

const item = (p: Partial<LicitacaoItem>): LicitacaoItem => ({
  id: 'x', numero: 'N', objeto: 'o', modalidade: 'PREGAO', etapa: 'ETP', etapaRotulo: 'ETP', situacao: 'EM_ANDAMENTO',
  valorEstimado: 1, valorHomologado: null, secretariaId: null, secretariaNome: null, processoId: null, contratoId: null,
  abertaEm: '2026-01-01T00:00:00Z', diasNaEtapa: 1, travada: false, mensagem: '', ...p,
})

describe('licitacao', () => {
  it('as colunas seguem a ordem da Lei 14.133', () => {
    expect(ETAPAS_ORDEM[0]).toBe('DFD')
    expect(ETAPAS_ORDEM.at(-1)).toBe('HOMOLOGACAO')
    expect(ETAPAS_ORDEM).toHaveLength(7)
  })

  it('agrupa so as em andamento; travadas primeiro e, entre elas, a mais antiga', () => {
    const g = agruparPorEtapa([
      item({ id: 'a', etapa: 'ETP', diasNaEtapa: 30 }),
      item({ id: 'b', etapa: 'ETP', diasNaEtapa: 12, travada: true }),
      item({ id: 'c', etapa: 'ETP', diasNaEtapa: 20, travada: true }),
      item({ id: 'd', etapa: 'EDITAL', situacao: 'CONCLUIDA' }),
    ])
    expect(g.ETP.map((i) => i.id)).toEqual(['c', 'b', 'a'])
    expect(g.EDITAL).toEqual([])
    expect(Object.keys(g)).toHaveLength(7)
  })

  it('formata dias e modalidade', () => {
    expect(formatarDias(6.3)).toBe('6,3 dias')
    expect(formatarDias(1)).toBe('1 dia')
    expect(formatarDias(null)).toBe('sem histórico')
    expect(rotuloModalidade('DIALOGO_COMPETITIVO')).toBe('Diálogo competitivo')
    expect(rotuloModalidade('OUTRA')).toBe('OUTRA')
  })
})
