import { describe, expect, it } from 'vitest'
import { mensagemParaUsuario, normalizarProblema } from '@/services/problem'

describe('RFC 7807 -> mensagem para o usuario', () => {
  it('422 de limite de aditivo mostra saldo, solicitado e limite em reais', () => {
    const msg = mensagemParaUsuario({
      status: 422,
      codigo: 'LIMITE_ADITIVO_EXCEDIDO',
      detalhes: { limiteAcrescimo: 250000, acrescimoAcumulado: 200000, saldoDisponivel: 50000, solicitado: 60000 },
    })
    expect(msg).toContain('art. 125')
    expect(msg).toMatch(/Saldo disponível: R\$\s50\.000,00/)
    expect(msg).toMatch(/Solicitado: R\$\s60\.000,00/)
    expect(msg).toMatch(/Limite: R\$\s250\.000,00/)
  })

  it('422 sem detalhes numericos ainda produz mensagem coerente', () => {
    const msg = mensagemParaUsuario({ status: 422, codigo: 'LIMITE_ADITIVO_EXCEDIDO' })
    expect(msg).toContain('limite legal')
    expect(msg).not.toContain('undefined')
  })

  it('login: credenciais invalidas e conta bloqueada (com minutos)', () => {
    expect(mensagemParaUsuario({ status: 401, codigo: 'CREDENCIAIS_INVALIDAS' })).toBe('E-mail ou senha incorretos.')
    expect(mensagemParaUsuario({ status: 429, codigo: 'CONTA_BLOQUEADA', tentarNovamenteEmSegundos: 840 })).toContain(
      '14 minutos',
    )
    expect(mensagemParaUsuario({ status: 429, codigo: 'CONTA_BLOQUEADA', tentarNovamenteEmSegundos: 20 })).toContain(
      '1 minuto.',
    )
    expect(mensagemParaUsuario({ status: 429, codigo: 'CONTA_BLOQUEADA' })).toContain('alguns minutos')
  })

  it('403 sem tenant tem texto proprio', () => {
    expect(mensagemParaUsuario({ status: 403, codigo: 'TENANT_AUSENTE' })).toContain('município')
  })

  it('codigo desconhecido usa o detail do servidor, e na falta dele um texto generico', () => {
    expect(mensagemParaUsuario({ status: 422, codigo: 'NOVO', detail: 'Texto do servidor' })).toBe('Texto do servidor')
    expect(mensagemParaUsuario({ status: 422 })).toBe('Não foi possível concluir a operação.')
  })

  it('normaliza resposta que nao e RFC 7807 (ex.: HTML de proxy)', () => {
    expect(normalizarProblema('<html>502</html>', 502).status).toBe(502)
    expect(normalizarProblema({ status: 422, codigo: 'X' }, 422).codigo).toBe('X')
  })
})
