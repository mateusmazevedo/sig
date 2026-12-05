import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { runInNewContext } from 'node:vm'
import { describe, expect, it } from 'vitest'
import { CHAVE_MODO_COR, lerEscolha, resolverEscuro } from '@/utils/modoCor'

const SCRIPT = readFileSync(resolve(__dirname, '../../public/modo-cor.js'), 'utf8')

/** Roda public/modo-cor.js (o script que evita o flash) num ambiente simulado e diz se ligou o modo escuro. */
function ligouEscuro(opcoes: { salvo?: string | null; sistemaEscuro?: boolean; storageQuebrado?: boolean }): boolean {
  const classes = new Set<string>()
  const raiz = { classList: { add: (c: string) => classes.add(c) }, style: {} as Record<string, string> }
  const ambiente = {
    localStorage: {
      getItem: (chave: string) => {
        if (opcoes.storageQuebrado) throw new Error('storage bloqueado')
        return chave === CHAVE_MODO_COR ? (opcoes.salvo ?? null) : null
      },
    },
    matchMedia: () => ({ matches: opcoes.sistemaEscuro ?? false }),
    document: { documentElement: raiz },
  }
  runInNewContext(SCRIPT, { ...ambiente, window: ambiente })
  return classes.has('dark')
}

describe('script anti-flash do modo escuro', () => {
  it('escolha explicita vence a preferencia do sistema', () => {
    expect(ligouEscuro({ salvo: 'dark', sistemaEscuro: false })).toBe(true)
    expect(ligouEscuro({ salvo: 'light', sistemaEscuro: true })).toBe(false)
  })

  it('sem escolha salva (ou "auto"), segue o sistema', () => {
    expect(ligouEscuro({ salvo: null, sistemaEscuro: true })).toBe(true)
    expect(ligouEscuro({ salvo: null, sistemaEscuro: false })).toBe(false)
    expect(ligouEscuro({ salvo: 'auto', sistemaEscuro: true })).toBe(true)
    expect(ligouEscuro({ salvo: 'auto', sistemaEscuro: false })).toBe(false)
  })

  it('storage bloqueado nao quebra a pagina: sem como ler a escolha, segue o sistema (como o composable)', () => {
    expect(ligouEscuro({ storageQuebrado: true, sistemaEscuro: true })).toBe(true)
    expect(ligouEscuro({ storageQuebrado: true, sistemaEscuro: false })).toBe(false)
  })

  it('usa a MESMA chave do composable (se uma mudar sem a outra, o flash volta)', () => {
    expect(SCRIPT).toContain(`'${CHAVE_MODO_COR}'`)
  })
})

describe('escolha manual e absoluta (utils/modoCor)', () => {
  it('escolha guardada vence o sistema, nos dois sentidos', () => {
    expect(resolverEscuro('dark', false)).toBe(true) // clicou na Lua com o SO claro: escuro e ponto
    expect(resolverEscuro('light', true)).toBe(false) // clicou no Sol com o SO escuro: claro e ponto
    expect(resolverEscuro('dark', true)).toBe(true)
    expect(resolverEscuro('light', false)).toBe(false)
  })

  it('sem escolha, acompanha o sistema', () => {
    expect(resolverEscuro(null, true)).toBe(true)
    expect(resolverEscuro(null, false)).toBe(false)
  })

  it('so "light" e "dark" contam como escolha; o antigo "auto" e lixo viram "nunca escolheu"', () => {
    expect(lerEscolha('light')).toBe('light')
    expect(lerEscolha('dark')).toBe('dark')
    for (const v of ['auto', '', 'Dark', 'true', null, undefined]) expect(lerEscolha(v)).toBeNull()
  })

  it('o script anti-flash e a funcao decidem IGUAL em todas as combinacoes (nao pode haver duas regras)', () => {
    for (const salvo of ['light', 'dark', 'auto', 'lixo', null]) {
      for (const sistemaEscuro of [true, false]) {
        expect(ligouEscuro({ salvo, sistemaEscuro }), `${salvo} / sistema escuro=${sistemaEscuro}`).toBe(
          resolverEscuro(lerEscolha(salvo), sistemaEscuro),
        )
      }
    }
  })
})
