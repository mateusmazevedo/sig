import { nextTick, onBeforeUnmount, watch, type Ref } from 'vue'

const FOCAVEIS =
  'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'

/** Varios dialogos podem se sobrepor durante a animacao: o scroll so destrava quando o ultimo fecha. */
let travas = 0
function travarScroll(travar: boolean) {
  travas = Math.max(0, travas + (travar ? 1 : -1))
  document.body.style.overflow = travas > 0 ? 'hidden' : ''
}

/**
 * Comportamento de dialogo acessivel para modal e slide-over:
 *  - Esc fecha (exceto dialogos "persistentes", que exigem uma acao explicita);
 *  - Tab circula dentro do painel (foco preso);
 *  - o foco vai para o primeiro campo ao abrir e volta ao elemento de origem ao fechar;
 *  - o scroll da pagina fica travado enquanto aberto.
 */
export function useDialogo(
  aberto: Ref<boolean>,
  painel: Ref<HTMLElement | null>,
  fechar: () => void,
  persistente: () => boolean = () => false,
) {
  let origem: HTMLElement | null = null
  let travado = false

  function aoTeclar(e: KeyboardEvent) {
    if (!aberto.value) return
    if (e.key === 'Escape' && !persistente()) {
      e.stopPropagation()
      fechar()
      return
    }
    if (e.key !== 'Tab' || !painel.value) return
    const itens = [...painel.value.querySelectorAll<HTMLElement>(FOCAVEIS)].filter((el) => el.offsetParent !== null)
    if (itens.length === 0) {
      e.preventDefault()
      painel.value.focus()
      return
    }
    const primeiro = itens[0]!
    const ultimo = itens[itens.length - 1]!
    const ativo = document.activeElement
    if (e.shiftKey && (ativo === primeiro || ativo === painel.value)) {
      e.preventDefault()
      ultimo.focus()
    } else if (!e.shiftKey && ativo === ultimo) {
      e.preventDefault()
      primeiro.focus()
    }
  }

  function liberar() {
    if (travado) {
      travado = false
      travarScroll(false)
    }
    document.removeEventListener('keydown', aoTeclar, true)
  }

  watch(
    aberto,
    async (abriu) => {
      if (abriu) {
        origem = document.activeElement as HTMLElement | null
        travado = true
        travarScroll(true)
        document.addEventListener('keydown', aoTeclar, true)
        await nextTick()
        const primeiro = painel.value?.querySelector<HTMLElement>('[data-autofocus]') ??
          painel.value?.querySelector<HTMLElement>(FOCAVEIS)
        ;(primeiro ?? painel.value)?.focus()
      } else {
        liberar()
        origem?.focus?.()
        origem = null
      }
    },
    { immediate: true },
  )

  onBeforeUnmount(liberar)
}
