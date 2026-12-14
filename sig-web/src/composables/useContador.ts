import { onBeforeUnmount, ref, watch, type Ref } from 'vue'

/**
 * Conta de forma suave ate o valor de origem (ease-out). Sem movimento quando o sistema pede reducao de movimento
 * (prefers-reduced-motion): o numero aparece direto. Valor null mantem o ultimo numero exibido.
 */
export function useContador(origem: () => number | null | undefined, duracao = 900): Ref<number> {
  const atual = ref(0)
  let frame = 0

  const reduzir = () => typeof window !== 'undefined' && window.matchMedia?.('(prefers-reduced-motion: reduce)').matches

  watch(
    origem,
    (alvo) => {
      if (alvo == null || !Number.isFinite(alvo)) return
      cancelAnimationFrame(frame)
      if (reduzir()) {
        atual.value = alvo
        return
      }
      const inicio = atual.value
      const t0 = performance.now()
      const passo = (agora: number) => {
        const p = Math.min(1, (agora - t0) / duracao)
        const eased = 1 - Math.pow(1 - p, 3)
        atual.value = inicio + (alvo - inicio) * eased
        if (p < 1) frame = requestAnimationFrame(passo)
        else atual.value = alvo
      }
      frame = requestAnimationFrame(passo)
    },
    { immediate: true },
  )

  onBeforeUnmount(() => cancelAnimationFrame(frame))
  return atual
}
