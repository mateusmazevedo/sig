import { describe, expect, it } from 'vitest'
import { nomeDoArquivo } from '@/services/downloadService'

describe('nomeDoArquivo', () => {
  it('le o filename simples e o entre aspas', () => {
    expect(nomeDoArquivo('attachment; filename=contratos.pdf', 'x.pdf')).toBe('contratos.pdf')
    expect(nomeDoArquivo('attachment; filename="folha-de-pagamento-2026-11.pdf"', 'x.pdf')).toBe('folha-de-pagamento-2026-11.pdf')
  })
  it('prefere o filename* codificado (acentos)', () => {
    expect(nomeDoArquivo("attachment; filename*=UTF-8''relat%C3%B3rio.pdf", 'x.pdf')).toBe('relatório.pdf')
  })
  it('sem cabecalho usa o nome padrao', () => {
    expect(nomeDoArquivo(undefined, 'padrao.pdf')).toBe('padrao.pdf')
    expect(nomeDoArquivo('inline', 'padrao.pdf')).toBe('padrao.pdf')
  })
})
