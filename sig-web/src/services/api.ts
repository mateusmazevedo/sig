import axios, { AxiosError } from 'axios'
import { useAuthStore } from '@/stores/authStore'
import { useNotificationStore } from '@/stores/notificationStore'
import type { ProblemDetail } from '@/types/api'
import { mensagemParaUsuario, normalizarProblema } from '@/services/problem'

declare module 'axios' {
  export interface AxiosRequestConfig {
    /** true: nao mostra alerta global de erro (revalidacoes em segundo plano, tema, etc.). */
    silent?: boolean
    /**
     * true: rota publica (login, tema por dominio). Nao leva o JWT e um 401 nao encerra a sessao
     * nem redireciona: significa "credenciais erradas", assunto do formulario.
     */
    publica?: boolean
  }
}

/**
 * Erro padronizado que as telas recebem no catch, qualquer que tenha sido a origem:
 *   try { ... } catch (e) { if (e instanceof ApiError && e.status === 400) mostrar(e.problem.erros) }
 */
export class ApiError extends Error {
  constructor(
    public readonly status: number,
    public readonly problem: ProblemDetail,
    mensagem: string,
  ) {
    super(mensagem)
    this.name = 'ApiError'
  }

  get codigo(): string | undefined {
    return this.problem.codigo
  }
}

export const api = axios.create({
  baseURL: import.meta.env.VITE_API_URL ?? '',
  timeout: 15_000,
  headers: { Accept: 'application/json, application/problem+json' },
})

// ---------------------------------------------------------------- request: injeta o JWT do Pinia
api.interceptors.request.use((config) => {
  if (config.publica) return config // nunca envia o token a rota publica
  const auth = useAuthStore()
  if (auth.token) config.headers.set('Authorization', `Bearer ${auth.token}`)
  return config
})

// ---------------------------------------------------------------- response: RFC 7807 global
let redirecionandoParaLogin = false

async function irParaLogin() {
  if (redirecionandoParaLogin) return // varias requisicoes 401 juntas redirecionam uma vez so
  redirecionandoParaLogin = true
  try {
    useAuthStore().encerrarSessao()
    const { router } = await import('@/router') // import tardio: o roteador tambem importa as stores
    if (router.currentRoute.value.name !== 'login') {
      await router.replace({ name: 'login', query: { redirect: router.currentRoute.value.fullPath } })
    }
  } finally {
    redirecionandoParaLogin = false
  }
}

api.interceptors.response.use(
  (resposta) => resposta,
  (erro: unknown) => {
    if (!axios.isAxiosError(erro)) return Promise.reject(erro)
    if (axios.isCancel(erro)) return Promise.reject(erro)
    return Promise.reject(tratarErro(erro))
  },
)

function tratarErro(erro: AxiosError): ApiError {
  const notificacoes = useNotificationStore()
  const silencioso = erro.config?.silent === true

  // sem resposta: rede fora, DNS, timeout, CORS
  if (!erro.response) {
    const problem: ProblemDetail = { status: 0, title: 'Sem conexão' }
    if (!silencioso) {
      notificacoes.erro('Sem conexão com o servidor. Verifique sua internet e tente novamente.', 'Sem conexão')
    }
    return new ApiError(0, problem, 'Sem conexão')
  }

  const status = erro.response.status
  const problem = normalizarProblema(erro.response.data, status)
  const mensagem = mensagemParaUsuario(problem)
  const erroApi = new ApiError(status, problem, mensagem)

  switch (status) {
    case 401:
      // sessao acabou: redireciona sempre, mesmo em requisicao silenciosa. Rota publica (login) nao:
      // la 401 e "e-mail ou senha incorretos" e o formulario cuida.
      if (!erro.config?.publica) void irParaLogin()
      break
    case 403:
      if (!silencioso) notificacoes.erro(mensagem, 'Acesso negado')
      break
    case 409:
      if (!silencioso) notificacoes.aviso(mensagem, 'Conflito')
      break
    case 422: // regra de negocio (limite de aditivo, contrato vencido...): o gestor precisa entender o motivo
      if (!silencioso) notificacoes.aviso(mensagem, 'Regra de negócio')
      break
    default:
      // 400 (campos) e 404 ficam para a tela decidir. 5xx: aviso generico, sem expor detalhe interno.
      if (status >= 500 && !silencioso) {
        notificacoes.erro('O serviço está indisponível no momento. Tente novamente em instantes.', 'Erro no servidor')
      }
  }
  return erroApi
}
