import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { autenticar } from '@/services/authService'
import { useAuthStore } from '@/stores/authStore'

vi.mock('@/services/authService', () => ({ autenticar: vi.fn() }))

const b64 = (o: object) => Buffer.from(JSON.stringify(o)).toString('base64url')
const tokenCom = (claims: object) => `${b64({ alg: 'HS256' })}.${b64(claims)}.assinatura`
const emUmaHora = () => Math.floor(Date.now() / 1000) + 3600

function resposta(token: string) {
  return { accessToken: token, tokenType: 'Bearer' as const, expiraEm: '', usuario: {} as never }
}

describe('authStore (login nativo)', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.mocked(autenticar).mockReset()
  })
  afterEach(() => vi.useRealTimers())

  it('entrar faz o POST com e-mail limpo, senha e dominio, e abre a sessao com o JWT', async () => {
    const token = tokenCom({
      sub: '1', exp: emUmaHora(), name: 'José Conceição', email: 'jose@rosario.gov.br',
      tenant_id: 'tenant-a', roles: ['PREFEITO', 'FISCAL'],
    })
    vi.mocked(autenticar).mockResolvedValue(resposta(token))
    const auth = useAuthStore()

    await auth.entrar('  jose@rosario.gov.br ', 'segredo', 'rosario')

    expect(autenticar).toHaveBeenCalledWith({ email: 'jose@rosario.gov.br', senha: 'segredo', dominio: 'rosario' })
    expect(auth.autenticado).toBe(true)
    expect(auth.token).toBe(token)
    expect(auth.tenantId).toBe('tenant-a')
    expect(auth.primeiroNome).toBe('José')
    expect(auth.papeis).toEqual(['PREFEITO', 'FISCAL'])
    expect(auth.temAlgumPapel('SECRETARIO', 'PREFEITO')).toBe(true)
    expect(auth.temAlgumPapel('FINANCEIRO')).toBe(false)
    expect(auth.sessaoValida()).toBe(true)
  })

  it('falha no login (401, 429, rede) propaga o erro e nao abre sessao', async () => {
    vi.mocked(autenticar).mockRejectedValue(new Error('401'))
    const auth = useAuthStore()

    await expect(auth.entrar('a@b.c', 'errada')).rejects.toThrow('401')

    expect(auth.autenticado).toBe(false)
    expect(auth.token).toBeNull()
  })

  it('recusa token expirado ou ilegivel vindo do servidor', async () => {
    const auth = useAuthStore()

    expect(() => auth.iniciarSessao('lixo')).toThrow()
    expect(() => auth.iniciarSessao(tokenCom({ sub: '1', exp: Math.floor(Date.now() / 1000) - 60 }))).toThrow()
    expect(auth.autenticado).toBe(false)
  })

  it('a sessao expira com o passar do tempo e e limpa', () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-03T12:00:00Z'))
    const auth = useAuthStore()
    auth.iniciarSessao(tokenCom({ sub: '1', exp: Math.floor(Date.now() / 1000) + 600, roles: ['PREFEITO'] }))
    expect(auth.sessaoValida()).toBe(true)

    vi.setSystemTime(new Date('2026-12-03T12:11:00Z')) // 11 min depois: passou dos 10 do token

    expect(auth.sessaoValida()).toBe(false)
    expect(auth.token).toBeNull()
  })

  it('encerrarSessao limpa o token', () => {
    const auth = useAuthStore()
    auth.iniciarSessao(tokenCom({ sub: '1', exp: emUmaHora() }))

    auth.encerrarSessao()

    expect(auth.autenticado).toBe(false)
    expect(auth.papeis).toEqual([])
  })
})
