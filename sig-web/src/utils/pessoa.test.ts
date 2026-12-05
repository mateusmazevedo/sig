import { describe, expect, it } from 'vitest'
import {
  apenasDigitos,
  celularValido,
  emailValido,
  formatarCelular,
  formatarCnpj,
  gradienteDoAvatar,
  iniciais,
  tempoRelativo,
} from '@/utils/pessoa'

describe('utilitarios de pessoa', () => {
  it('iniciais: primeira e ultima palavra, em maiusculas', () => {
    expect(iniciais('Maria de Souza Lima')).toBe('ML')
    expect(iniciais('  joão  ')).toBe('J')
    expect(iniciais('')).toBe('?')
    expect(iniciais('Equipe Aetos (master)')).toBe('EA')
    expect(iniciais('(?)')).toBe('?')
  })

  it('o avatar de um nome e sempre o mesmo', () => {
    expect(gradienteDoAvatar('Maria Souza')).toBe(gradienteDoAvatar('Maria Souza'))
  })

  it('tempo relativo em portugues', () => {
    const agora = new Date('2026-12-03T12:00:00Z').getTime()
    const antes = (ms: number) => new Date(agora - ms).toISOString()
    expect(tempoRelativo(null)).toBe('Nunca acessou')
    expect(tempoRelativo(antes(10_000), agora)).toBe('agora mesmo')
    expect(tempoRelativo(antes(5 * 60_000), agora)).toBe('há 5 minutos')
    expect(tempoRelativo(antes(3 * 3_600_000), agora)).toBe('há 3 horas')
    expect(tempoRelativo(antes(86_400_000), agora)).toBe('ontem')
    expect(tempoRelativo(antes(3 * 86_400_000), agora)).toBe('há 3 dias')
    expect(tempoRelativo('lixo', agora)).toBe('—')
  })

  it('mascara de CNPJ enquanto digita e extracao de digitos', () => {
    expect(formatarCnpj('11')).toBe('11')
    expect(formatarCnpj('11222')).toBe('11.222')
    expect(formatarCnpj('11222333000181')).toBe('11.222.333/0001-81')
    expect(formatarCnpj('11.222.333/0001-81999')).toBe('11.222.333/0001-81')
    expect(apenasDigitos('11.222.333/0001-81')).toBe('11222333000181')
  })

  it('mascara de celular enquanto digita, em 10 e 11 digitos', () => {
    expect(formatarCelular('')).toBe('')
    expect(formatarCelular('9')).toBe('(9')
    expect(formatarCelular('98')).toBe('(98')
    expect(formatarCelular('989')).toBe('(98) 9')
    expect(formatarCelular('9833334444')).toBe('(98) 3333-4444')
    expect(formatarCelular('98988887777')).toBe('(98) 98888-7777')
    expect(formatarCelular('(98) 98888-7777999')).toBe('(98) 98888-7777')
    expect(apenasDigitos(formatarCelular('98988887777'))).toBe('98988887777')
  })

  it('celular valido: DDD + numero de 10 ou 11 digitos, DDD sem zero', () => {
    expect(celularValido('(98) 98888-7777')).toBe(true)
    expect(celularValido('(98) 3333-4444')).toBe(true)
    expect(celularValido('(98) 8888-777')).toBe(false)
    expect(celularValido('0988887777')).toBe(false)
  })

  it('validacao simples de e-mail', () => {
    expect(emailValido('maria@rosario.gov.br')).toBe(true)
    expect(emailValido(' maria@rosario.gov.br ')).toBe(true)
    for (const ruim of ['', 'maria', 'maria@', '@rosario.gov.br', 'a b@c.com', 'a@b']) {
      expect(emailValido(ruim)).toBe(false)
    }
  })
})
