import { describe, expect, it } from 'vitest'
import { extrairSubdominio, resolverMunicipio } from '@/utils/dominio'

const BASE = 'sig.exemplo.gov.br'

describe('subdominio do municipio', () => {
  it('extrai o primeiro rotulo sobre o dominio base', () => {
    expect(extrairSubdominio('rosario.sig.exemplo.gov.br', { dominioBase: BASE })).toBe('rosario')
    expect(extrairSubdominio('SaoLuis.SIG.Exemplo.gov.br', { dominioBase: BASE })).toBe('saoluis')
    expect(extrairSubdominio('sao-luis.sig.exemplo.gov.br', { dominioBase: BASE })).toBe('sao-luis')
  })

  it('o proprio dominio base, outro site ou dois niveis nao identificam municipio', () => {
    expect(extrairSubdominio(BASE, { dominioBase: BASE })).toBeNull()
    expect(extrairSubdominio('rosario.outro-site.com', { dominioBase: BASE })).toBeNull()
    expect(extrairSubdominio('a.b.sig.exemplo.gov.br', { dominioBase: BASE })).toBeNull()
  })

  it('em producao (sem override nem padrao) localhost nao tem municipio', () => {
    expect(extrairSubdominio('localhost', { dominioBase: BASE })).toBeNull()
    expect(extrairSubdominio('localhost')).toBeNull()
  })

  it('em desenvolvimento, override e padrao resolvem o localhost; override vence', () => {
    expect(extrairSubdominio('localhost', { padrao: 'rosario' })).toBe('rosario')
    expect(extrairSubdominio('localhost', { padrao: 'rosario', override: 'saoluis' })).toBe('saoluis')
  })

  it('valor invalido e ignorado', () => {
    expect(extrairSubdominio('localhost', { override: "x'; drop table", padrao: 'rosario' })).toBe('rosario')
    expect(extrairSubdominio('localhost', { padrao: 'ros ario' })).toBeNull()
  })
})

describe('resolverMunicipio (tela de login)', () => {
  const base = { dominioBase: BASE, emDev: false }

  it('localhost e 127.0.0.1 sem ?dominio caem em saoluis (o redirect nao entra na conta)', () => {
    expect(resolverMunicipio({ ...base, hostname: 'localhost', search: '?redirect=/despachos' })).toBe('saoluis')
    expect(resolverMunicipio({ ...base, hostname: '127.0.0.1', search: '' })).toBe('saoluis')
    expect(resolverMunicipio({ ...base, hostname: '[::1]', search: '' })).toBe('saoluis')
  })

  it('?dominio= vence o padrao em loopback, mesmo fora de desenvolvimento', () => {
    expect(resolverMunicipio({ ...base, hostname: 'localhost', search: '?dominio=rosario' })).toBe('rosario')
    expect(resolverMunicipio({ ...base, hostname: 'localhost', search: '?dominio=xyz;drop', defaultTenant: 'rosario' })).toBe('rosario')
  })

  it('VITE_DEFAULT_TENANT, quando definido, substitui saoluis em localhost', () => {
    expect(resolverMunicipio({ ...base, hostname: 'localhost', search: '', defaultTenant: 'rosario' })).toBe('rosario')
  })

  it('subdominio do municipio vence tudo', () => {
    expect(resolverMunicipio({ ...base, hostname: 'rosario.sig.exemplo.gov.br', search: '?dominio=saoluis' })).toBe('rosario')
  })

  it('host real sem subdominio e fora de dev: sem municipio (estrito), ?dominio ignorado', () => {
    expect(resolverMunicipio({ ...base, hostname: 'sig.exemplo.gov.br', search: '' })).toBeNull()
    expect(resolverMunicipio({ ...base, hostname: 'sig.exemplo.gov.br', search: '?dominio=saoluis' })).toBeNull()
    expect(resolverMunicipio({ ...base, hostname: 'sig.exemplo.gov.br', search: '', defaultTenant: 'saoluis' })).toBeNull()
  })

  it('em desenvolvimento num host real, ?dominio e o padrao de ambiente funcionam', () => {
    expect(resolverMunicipio({ ...base, emDev: true, hostname: 'app.exemplo.test', search: '?dominio=rosario' })).toBe('rosario')
    expect(resolverMunicipio({ ...base, emDev: true, hostname: 'app.exemplo.test', search: '', defaultTenant: 'saoluis' })).toBe('saoluis')
  })
})
