import { describe, expect, it } from 'vitest'
import { ApiError } from '@/services/api'
import { useModuloFiscal } from '@/composables/useModuloFiscal'

describe('useModuloFiscal', () => {
  it('com dados: preenche e encerra o carregamento', async () => {
    const m = useModuloFiscal(() => Promise.resolve({ ok: 1 }))
    const pendente = m.carregar()
    expect(m.carregando.value).toBe(true)
    await pendente
    expect(m.dados.value).toEqual({ ok: 1 })
    expect(m.carregando.value).toBe(false)
    expect(m.erro.value).toBe(false)
    expect(m.vazio.value).toBe(false)
  })

  it('404 vira estado vazio, nao erro', async () => {
    const m = useModuloFiscal(() => Promise.reject(new ApiError(404, { title: 'x', status: 404 }, 'x')))
    await m.carregar()
    expect(m.vazio.value).toBe(true)
    expect(m.erro.value).toBe(false)
    expect(m.dados.value).toBeNull()
  })

  it('outras falhas viram erro e permitem nova tentativa', async () => {
    let falhar = true
    const m = useModuloFiscal(() => (falhar ? Promise.reject(new Error('rede')) : Promise.resolve('ok')))
    await m.carregar()
    expect(m.erro.value).toBe(true)
    expect(m.vazio.value).toBe(false)
    falhar = false
    await m.carregar()
    expect(m.erro.value).toBe(false)
    expect(m.dados.value).toBe('ok')
  })
})
