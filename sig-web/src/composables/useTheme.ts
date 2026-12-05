import { readonly, ref } from 'vue'
import { ApiError } from '@/services/api'
import { buscarTema } from '@/services/painelService'
import type { TemaTenant } from '@/types/api'
import { clarear, corSobre, escurecer, FUNDO_ESCURO, hexParaRgb, misturar, paraFundoEscuro, paraTextoBranco, rgbParaHex, tripla } from '@/utils/color'

/** Singleton do modulo: header, login e demais telas leem o mesmo tema. */
const tema = ref<TemaTenant | null>(null)

const chaveDoTenant = (tenantId: string) => `sig:tema:${tenantId}`
const chaveDoDominio = (dominio: string) => `sig:tema:dominio:${dominio}`
const COR_PADRAO = '#1e3a5f'
const COR_BARRA_ESCURA = '#0f172a'
const VARIAVEIS = [
  '--tema-primary', '--tema-primary-dark', '--tema-primary-light', '--tema-on-primary', '--tema-accent',
  '--tema-dm-primary', '--tema-dm-primary-dark', '--tema-dm-primary-light', '--tema-dm-on-primary', '--tema-dm-accent',
]

/** Cor da barra de status do celular (PWA): a do municipio no claro, escura no escuro. */
let corBarraClara = COR_PADRAO
export function aplicarCorDaBarra() {
  const escuro = document.documentElement.classList.contains('dark')
  document.querySelector('meta[name="theme-color"]')?.setAttribute('content', escuro ? COR_BARRA_ESCURA : corBarraClara)
}

export type ResultadoTema = 'ok' | 'desconhecido' | 'erro'

/** So http(s) ou caminho do proprio site: o brasao vem do servidor e vai para um <img src>. */
function urlSegura(url: string | null | undefined): string | null {
  if (!url) return null
  try {
    const u = new URL(url, window.location.origin)
    return u.protocol === 'https:' || u.protocol === 'http:' ? u.toString() : null
  } catch {
    return null
  }
}

/**
 * Injeta o tema no :root. Cada variavel e uma tripla "r g b" (ver tailwind.config.ts), entao
 * classes como bg-primary, text-primary-contrast e border-primary/30 passam a refletir o municipio.
 */
export function aplicarTema(t: TemaTenant): TemaTenant {
  const original = hexParaRgb(t.cores.primaria) ?? hexParaRgb(COR_PADRAO)!
  const secundaria = hexParaRgb(t.cores.secundaria)
  const raiz = document.documentElement.style
  const definir = (nome: string, rgb: ReturnType<typeof hexParaRgb> & object) => raiz.setProperty(nome, tripla(rgb))

  // MODO CLARO: a cor do municipio, escurecida SO se for clara demais para segurar texto branco (>= 4,5:1).
  // Vale tambem para a cor usada como texto/icone sobre fundo branco. Azul-marinho e verde-floresta ficam como estao;
  // amarelo e verde-limao viram ocre e oliva legiveis, e o texto sobre a cor e sempre o branco.
  const primaria = paraTextoBranco(original)
  definir('--tema-primary', primaria)
  definir('--tema-primary-dark', escurecer(primaria))
  definir('--tema-primary-light', clarear(primaria))
  definir('--tema-on-primary', corSobre(primaria))

  // MODO ESCURO: a mesma cor, clareada so o suficiente para contrastar 4,5:1 com o fundo escuro, e o texto
  // sobre ela recalculado. Um azul-marinho vira azul-aco legivel em vez de sumir no fundo.
  const clara = paraFundoEscuro(original)
  definir('--tema-dm-primary', clara)
  definir('--tema-dm-primary-dark', escurecer(clara, 0.3))
  definir('--tema-dm-primary-light', misturar(clara, FUNDO_ESCURO, 0.85))
  definir('--tema-dm-on-primary', corSobre(clara))

  if (secundaria) {
    definir('--tema-accent', paraTextoBranco(secundaria))
    definir('--tema-dm-accent', paraFundoEscuro(secundaria))
  } else {
    raiz.removeProperty('--tema-accent')
    raiz.removeProperty('--tema-dm-accent')
  }

  corBarraClara = rgbParaHex(primaria)
  aplicarCorDaBarra()
  document.title = `SIG · ${t.nome}`

  const aplicado: TemaTenant = { ...t, brasaoUrl: urlSegura(t.brasaoUrl) }
  tema.value = aplicado
  return aplicado
}

function lerCache(chave: string): TemaTenant | null {
  try {
    const bruto = localStorage.getItem(chave)
    return bruto ? (JSON.parse(bruto) as TemaTenant) : null
  } catch {
    return null
  }
}

function gravarCache(chave: string, t: TemaTenant) {
  try {
    localStorage.setItem(chave, JSON.stringify(t))
  } catch {
    /* cota cheia ou modo privado: so perde a pintura instantanea */
  }
}

function apagarCache(chave: string) {
  try {
    localStorage.removeItem(chave)
  } catch {
    /* ignora */
  }
}

export function useTheme() {
  /**
   * Tela de login: o municipio ainda nao e conhecido pelo token, so pelo subdominio da URL.
   * Pinta o tema em cache na hora (sem "flash" da cor padrao) e confirma pela rota PUBLICA.
   *  - 'ok'           tema aplicado (da rede ou, sem rede, do cache)
   *  - 'desconhecido' o servidor nao conhece o subdominio (404): nao ha municipio para entrar
   *  - 'erro'         falha de rede sem nada em cache
   */
  async function carregarPorDominio(dominio: string): Promise<ResultadoTema> {
    const chave = chaveDoDominio(dominio)
    const emCache = lerCache(chave)
    if (emCache) aplicarTema(emCache)
    try {
      gravarCache(chave, aplicarTema(await buscarTema(dominio)))
      return 'ok'
    } catch (e) {
      if (e instanceof ApiError && e.status === 404) {
        apagarCache(chave)
        limpar()
        return 'desconhecido'
      }
      return emCache ? 'ok' : 'erro'
    }
  }

  /**
   * Usuario logado: tema do municipio do token. Pinta o do cache primeiro e depois confirma com o
   * servidor; offline, o do cache continua valendo.
   */
  async function carregar(tenantId: string) {
    const chave = chaveDoTenant(tenantId)
    const emCache = lerCache(chave)
    if (emCache) aplicarTema(emCache)
    try {
      gravarCache(chave, aplicarTema(await buscarTema()))
    } catch {
      /* mantem o do cache ou o padrao; o tema nunca impede o uso do app */
    }
  }

  /** Logout / troca de municipio: volta ao tema padrao. */
  function limpar() {
    const raiz = document.documentElement.style
    VARIAVEIS.forEach((v) => raiz.removeProperty(v))
    corBarraClara = COR_PADRAO
    aplicarCorDaBarra()
    document.title = 'SIG'
    tema.value = null
  }

  return { tema: readonly(tema), carregar, carregarPorDominio, limpar }
}
