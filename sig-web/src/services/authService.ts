import { api } from '@/services/api'
import type { LoginRequest, LoginResposta, UsuarioResumo } from '@/types/api'

/**
 * POST /api/v1/auth/login. "publica": nao leva Authorization e um 401 aqui NAO derruba a sessao
 * nem redireciona (e so "senha errada"); "silent": quem mostra o erro e o formulario, no lugar.
 */
export const autenticar = (corpo: LoginRequest) =>
  api.post<LoginResposta>('/api/v1/auth/login', corpo, { publica: true, silent: true }).then((r) => r.data)

/** Dados atuais do usuario logado; um usuario desativado depois do login recebe 401 aqui. */
export const buscarUsuarioAtual = () => api.get<UsuarioResumo>('/api/v1/usuarios/me').then((r) => r.data)
