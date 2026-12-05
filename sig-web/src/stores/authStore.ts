import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { autenticar } from '@/services/authService'
import type { LoginResposta, Papel } from '@/types/api'
import { decodificarJwt, expirou, papeisDe } from '@/utils/jwt'

const STORAGE_KEY = 'sig:token'
/** Mesmo nome de cache do vite.config.ts: o painel offline nunca pode sobreviver ao logout. */
const CACHE_PAINEL = 'sig-painel-de-bolso'

function lerArmazenado(): string | null {
  try {
    return sessionStorage.getItem(STORAGE_KEY)
  } catch {
    return null
  }
}

/**
 * Sessao do usuario. O JWT fica em memoria (Pinia) e em sessionStorage (so para sobreviver a um
 * F5; fecha com a aba). Risco assumido: sessionStorage e legivel por script injetado (XSS), por isso
 * a CSP do deploy deve bloquear scripts de terceiros. Alternativa mais forte, se o risco nao for
 * aceito: cookie HttpOnly emitido pela API. O token dura 4 h e nao ha renovacao: ao expirar, volta ao login.
 */
export const useAuthStore = defineStore('auth', () => {
  const token = ref<string | null>(lerArmazenado())

  const claims = computed(() => (token.value ? decodificarJwt(token.value) : null))
  const papeis = computed<Papel[]>(() => papeisDe(claims.value))
  const tenantId = computed(() => claims.value?.tenant_id ?? null)
  const email = computed(() => claims.value?.email ?? '')
  const nome = computed(() => claims.value?.name ?? email.value)
  const primeiroNome = computed(() => nome.value.split(' ')[0] ?? '')
  const autenticado = computed(() => !!token.value)
  const deveTrocarSenha = computed(() => claims.value?.trocar_senha === true)
  const id = computed(() => claims.value?.sub ?? null)

  /** Confere a expiracao no momento da chamada (um computed nao "sente" o tempo passar). */
  function sessaoValida(): boolean {
    const c = claims.value
    if (!c || expirou(c)) {
      if (token.value) limparLocal()
      return false
    }
    return true
  }

  function iniciarSessao(accessToken: string) {
    const c = decodificarJwt(accessToken)
    if (!c || expirou(c, 0)) throw new Error('Token inválido ou expirado')
    token.value = accessToken
    try {
      sessionStorage.setItem(STORAGE_KEY, accessToken)
    } catch {
      /* modo privado: segue so em memoria */
    }
  }

  /**
   * Login: POST JSON { email, senha, dominio } e abre a sessao com o JWT devolvido.
   * Erros chegam como ApiError (401 credenciais, 429 conta bloqueada, 0 sem rede) para a tela tratar.
   */
  async function entrar(emailInformado: string, senha: string, dominio?: string): Promise<LoginResposta> {
    const resposta = await autenticar({ email: emailInformado.trim(), senha, dominio })
    iniciarSessao(resposta.accessToken)
    return resposta
  }

  function temAlgumPapel(...necessarios: Papel[]): boolean {
    return necessarios.some((p) => papeis.value.includes(p))
  }

  function limparLocal() {
    token.value = null
    try {
      sessionStorage.removeItem(STORAGE_KEY)
    } catch {
      /* ignora */
    }
    // dados agregados em cache pelo service worker pertencem ao usuario que saiu
    if (typeof caches !== 'undefined') void caches.delete(CACHE_PAINEL)
  }

  /** Sessao expirada ou rejeitada (401): limpa; quem chamou decide para onde ir. */
  function encerrarSessao() {
    limparLocal()
  }

  /** Saida voluntaria: limpa a sessao e volta para a tela de login do municipio. */
  async function sair() {
    limparLocal()
    const { router } = await import('@/router') // import tardio: o roteador tambem importa esta store
    await router.replace({ name: 'login' })
  }

  return {
    token, id, papeis, tenantId, email, nome, primeiroNome, autenticado, deveTrocarSenha,
    sessaoValida, iniciarSessao, entrar, temAlgumPapel, encerrarSessao, sair,
  }
})
