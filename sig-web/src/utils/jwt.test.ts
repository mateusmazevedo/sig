import { describe, expect, it } from 'vitest'
import { decodificarJwt, expirou, papeisDe } from '@/utils/jwt'

const b64 = (o: object) => Buffer.from(JSON.stringify(o)).toString('base64url')
const token = (claims: object) => `${b64({ alg: 'HS256' })}.${b64(claims)}.assinatura`

describe('JWT (leitura para a interface)', () => {
  const exp = Math.floor(Date.now() / 1000) + 3600

  it('le nome (com acentos), e-mail, tenant e papeis', () => {
    const c = decodificarJwt(
      token({ sub: '1', exp, name: 'José Conceição', email: 'jose@rosario.gov.br', tenant_id: 'abc', roles: ['PREFEITO'] }),
    )
    expect(c?.name).toBe('José Conceição')
    expect(c?.email).toBe('jose@rosario.gov.br')
    expect(c?.tenant_id).toBe('abc')
    expect(papeisDe(c)).toEqual(['PREFEITO'])
  })

  it('devolve null para token malformado ou sem exp', () => {
    expect(decodificarJwt('lixo')).toBeNull()
    expect(decodificarJwt('a.b.c')).toBeNull()
    expect(decodificarJwt(token({ sub: '1' }))).toBeNull()
  })

  it('sem papeis devolve lista vazia', () => {
    expect(papeisDe(null)).toEqual([])
    expect(papeisDe({ sub: '1', exp })).toEqual([])
  })

  it('detecta expiracao com folga de 10 s', () => {
    const agora = Date.now()
    expect(expirou({ sub: '1', exp: Math.floor(agora / 1000) + 5 }, 10, agora)).toBe(true)
    expect(expirou({ sub: '1', exp: Math.floor(agora / 1000) + 600 }, 10, agora)).toBe(false)
  })
})
