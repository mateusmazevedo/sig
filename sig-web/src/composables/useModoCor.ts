import { createSharedComposable, useEventListener, useMediaQuery } from '@vueuse/core'
import { computed, ref, watch } from 'vue'
import { aplicarCorDaBarra } from '@/composables/useTheme'
import { CHAVE_MODO_COR, lerEscolha, resolverEscuro, type Escolha } from '@/utils/modoCor'

export { CHAVE_MODO_COR }

function lerSalvo(): Escolha | null {
  try {
    return lerEscolha(localStorage.getItem(CHAVE_MODO_COR))
  } catch {
    return null // storage bloqueado: segue o sistema
  }
}

function gravar(escolha: Escolha) {
  try {
    localStorage.setItem(CHAVE_MODO_COR, escolha)
  } catch {
    /* sem storage: a escolha vale so ate fechar a aba */
  }
}

const DURACAO_TROCA_MS = 350

/**
 * Modo claro/escuro com a ESCOLHA MANUAL ABSOLUTA (regra em utils/modoCor.ts).
 *
 * Por que nao o useDark do VueUse: quando a pessoa escolhia o mesmo modo que o sistema usava, ele guardava
 * "auto" e voltava a seguir o sistema; ao trocar o modo do SO a tela mudava sozinha, brigando com o botao.
 * Aqui clicar em Lua/Sol grava "dark"/"light" e pronto: o `prefers-color-scheme` so e consultado
 * enquanto nao existe escolha guardada.
 *
 * Compartilhado: todos os botoes da aplicacao usam o mesmo estado.
 */
export const useModoCor = createSharedComposable(() => {
  const escolha = ref<Escolha | null>(lerSalvo())
  const sistemaEscuro = useMediaQuery('(prefers-color-scheme: dark)')
  const escuro = computed(() => resolverEscuro(escolha.value, sistemaEscuro.value))

  // outra aba mudou a escolha: acompanha (o evento "storage" so dispara nas OUTRAS abas)
  useEventListener(window, 'storage', (e: StorageEvent) => {
    if (e.key === CHAVE_MODO_COR || e.key === null) escolha.value = lerSalvo()
  })

  let timer: ReturnType<typeof setTimeout> | undefined
  /** Liga a transicao de cores so durante a troca (hover e foco continuam instantaneos). */
  function animarTroca() {
    const raiz = document.documentElement
    raiz.classList.add('trocando-modo')
    clearTimeout(timer)
    timer = setTimeout(() => raiz.classList.remove('trocando-modo'), DURACAO_TROCA_MS)
  }

  /** Aplica no <html>: classe `dark` (Tailwind) e color-scheme (barras de rolagem, campos e menus nativos). */
  watch(
    escuro,
    (e) => {
      const raiz = document.documentElement
      raiz.classList.toggle('dark', e)
      raiz.style.colorScheme = e ? 'dark' : 'light'
      aplicarCorDaBarra()
    },
    { immediate: true, flush: 'sync' },
  )

  /** Clique no Sol/Lua: inverte o modo VISIVEL agora e guarda como escolha explicita. */
  function alternar() {
    animarTroca()
    const nova: Escolha = escuro.value ? 'light' : 'dark'
    escolha.value = nova
    gravar(nova)
  }

  return { escuro, escolha, alternar }
})
