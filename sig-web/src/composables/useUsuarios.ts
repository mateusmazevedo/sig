import { watchDebounced } from '@vueuse/core'
import { computed, ref } from 'vue'
import { ApiError } from '@/services/api'
import { alterarStatus, listarUsuarios, redefinirSenha } from '@/services/usuariosService'
import { useNotificationStore } from '@/stores/notificationStore'
import type { UsuarioItem } from '@/types/api'

export type FiltroStatus = 'todos' | 'ativos' | 'inativos'

const TAMANHO = 10

/**
 * Estado da tela de Gestao de Acessos: lista paginada com busca (com debounce), filtro de status e as
 * acoes por linha. O interruptor e OTIMISTA (muda na hora e desfaz se a API recusar) e respostas
 * antigas nunca sobrescrevem as novas (digitar rapido na busca dispara varias requisicoes).
 */
export function useUsuarios() {
  const notificacoes = useNotificationStore()

  const itens = ref<UsuarioItem[]>([])
  const total = ref(0)
  const totalPaginas = ref(0)
  const pagina = ref(0)
  const busca = ref('')
  const filtro = ref<FiltroStatus>('todos')
  const carregando = ref(true)
  const erro = ref(false)
  const processando = ref<Set<string>>(new Set())

  const filtrando = computed(() => busca.value.trim() !== '' || filtro.value !== 'todos')

  let ultimaRequisicao = 0

  async function carregar() {
    const minha = ++ultimaRequisicao
    carregando.value = true
    erro.value = false
    try {
      const r = await listarUsuarios({
        busca: busca.value.trim(),
        ativo: filtro.value === 'todos' ? undefined : filtro.value === 'ativos',
        pagina: pagina.value,
        tamanho: TAMANHO,
      })
      if (minha !== ultimaRequisicao) return // chegou depois de uma busca mais nova: descarta
      // apagou a ultima linha da ultima pagina: volta uma pagina em vez de mostrar uma tela vazia
      if (r.conteudo.length === 0 && r.pagina > 0 && r.totalPaginas > 0) {
        pagina.value = r.totalPaginas - 1
        return carregar()
      }
      itens.value = r.conteudo
      total.value = r.total
      totalPaginas.value = r.totalPaginas
    } catch {
      if (minha !== ultimaRequisicao) return
      erro.value = true
    } finally {
      if (minha === ultimaRequisicao) carregando.value = false
    }
  }

  function irParaPagina(p: number) {
    pagina.value = Math.max(0, Math.min(p, Math.max(0, totalPaginas.value - 1)))
    void carregar()
  }

  function definirFiltro(f: FiltroStatus) {
    if (filtro.value === f) return
    filtro.value = f
    pagina.value = 0
    void carregar()
  }

  // busca: espera 350 ms sem digitar e volta para a primeira pagina
  watchDebounced(
    busca,
    () => {
      pagina.value = 0
      void carregar()
    },
    { debounce: 350 },
  )

  /** Troca a linha pela versao devolvida pela API (ex.: depois de editar os perfis). */
  function substituir(atualizado: UsuarioItem) {
    const i = itens.value.findIndex((x) => x.id === atualizado.id)
    if (i >= 0) itens.value[i] = { ...itens.value[i], ...atualizado }
  }

  function marcar(id: string, emAndamento: boolean) {
    const novo = new Set(processando.value)
    if (emAndamento) novo.add(id)
    else novo.delete(id)
    processando.value = novo
  }

  async function alternarStatus(usuario: UsuarioItem, ativo: boolean) {
    if (processando.value.has(usuario.id)) return
    const anterior = usuario.ativo
    usuario.ativo = ativo // otimista
    marcar(usuario.id, true)
    try {
      const atualizado = await alterarStatus(usuario.id, ativo)
      Object.assign(usuario, atualizado)
      notificacoes.sucesso(
        ativo ? `${usuario.nome} voltou a ter acesso.` : `${usuario.nome} não acessa mais o sistema.`,
        ativo ? 'Usuário ativado' : 'Usuário inativado',
      )
      // com filtro de status ativo, a linha deixa de pertencer a ele
      if (filtro.value !== 'todos') setTimeout(() => void carregar(), 600)
    } catch (e) {
      usuario.ativo = anterior // desfaz
      // 403/409/422/5xx ja foram avisados pelo interceptor; os demais, aqui
      if (e instanceof ApiError && e.status === 404) {
        notificacoes.erro('Este usuário não existe mais. A lista foi atualizada.')
        void carregar()
      }
    } finally {
      marcar(usuario.id, false)
    }
  }

  /** @returns a senha provisoria (mostrada uma unica vez) ou null se a API recusou */
  async function redefinir(usuario: UsuarioItem): Promise<string | null> {
    marcar(usuario.id, true)
    try {
      const r = await redefinirSenha(usuario.id)
      usuario.deveTrocarSenha = true
      usuario.bloqueadoAte = null
      return r.senhaTemporaria
    } catch {
      return null
    } finally {
      marcar(usuario.id, false)
    }
  }

  return {
    itens, total, totalPaginas, pagina, busca, filtro, filtrando, carregando, erro, processando,
    tamanho: TAMANHO,
    carregar, irParaPagina, definirFiltro, alternarStatus, redefinir, substituir,
  }
}
