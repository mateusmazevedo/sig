import { api } from '@/services/api'
import type {
  AlterarContatoRequest,
  AlterarPerfisRequest,
  AlterarSenhaRequest,
  CriarUsuarioRequest,
  Pagina,
  PerfilOpcao,
  SenhaTemporaria,
  UsuarioCriado,
  UsuarioItem,
} from '@/types/api'

const BASE = '/api/v1/usuarios'

export interface FiltroUsuarios {
  busca?: string
  ativo?: boolean
  pagina?: number
  tamanho?: number
}

export const listarUsuarios = (f: FiltroUsuarios = {}, silent = false) =>
  api
    .get<Pagina<UsuarioItem>>(BASE, {
      params: { busca: f.busca || undefined, ativo: f.ativo, pagina: f.pagina ?? 0, tamanho: f.tamanho ?? 10 },
      silent,
    })
    .then((r) => r.data)

export const listarPerfis = () => api.get<PerfilOpcao[]>(`${BASE}/perfis`).then((r) => r.data)

/** silent: o formulario mostra os erros no proprio lugar (campo duplicado, regra de negocio). */
export const criarUsuario = (corpo: CriarUsuarioRequest) =>
  api.post<UsuarioCriado>(BASE, corpo, { silent: true }).then((r) => r.data)

export const alterarStatus = (id: string, ativo: boolean) =>
  api.put<UsuarioItem>(`${BASE}/${id}/status`, { ativo }).then((r) => r.data)

/** silent: o painel de edicao mostra os erros (403, 404, 409, 422) no proprio lugar. */
export const alterarSecretaria = (id: string, secretariaId: string | null) =>
  api.put<UsuarioItem>(`${BASE}/${id}/secretaria`, { secretariaId }, { silent: true }).then((r) => r.data)

export const alterarPerfis = (id: string, corpo: AlterarPerfisRequest) =>
  api.put<UsuarioItem>(`${BASE}/${id}/perfis`, corpo, { silent: true }).then((r) => r.data)

/** silent: o formulario mostra o erro de formato do celular no proprio campo. */
export const alterarContato = (id: string, corpo: AlterarContatoRequest) =>
  api.put<UsuarioItem>(`${BASE}/${id}/contato`, corpo, { silent: true }).then((r) => r.data)

export const redefinirSenha = (id: string) =>
  api.post<SenhaTemporaria>(`${BASE}/${id}/redefinir-senha`).then((r) => r.data)

/** Troca da PROPRIA senha. silent: o dialogo mostra o erro (senha atual errada, senha fraca) no campo. */
export const alterarPropriaSenha = (corpo: AlterarSenhaRequest) =>
  api.put<void>(`${BASE}/me/senha`, corpo, { silent: true }).then(() => undefined)
