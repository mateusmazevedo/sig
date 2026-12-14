<script setup lang="ts">
import { computed } from 'vue'
import NumeroAnimado from '@/components/ui/NumeroAnimado.vue'

/**
 * Indicador de destaque: rotulo pequeno em caixa-alta, valor grande e, se houver, a variacao com seta.
 * Variacao boa = esmeralda; alerta (bom: false) = ambar. Sem pilula: so seta, numero e texto.
 */
const props = withDefaults(
  defineProps<{
    rotulo: string
    valor: number | null | undefined
    formato?: (n: number) => string
    delta?: { valor: number; rotulo?: string; bom?: boolean }
    detalhe?: string
  }>(),
  { formato: (n: number) => new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 0 }).format(n) },
)

const deltaTexto = computed(() => {
  if (!props.delta) return ''
  const v = props.delta.valor
  const sinal = v > 0 ? '+' : ''
  return `${sinal}${new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 1 }).format(v)}`
})
</script>

<template>
  <div class="cartao min-w-0">
    <p class="text-[11px] font-medium uppercase tracking-wider text-slate-500 dark:text-slate-400">{{ rotulo }}</p>
    <p class="mt-2 text-2xl font-semibold tracking-tight text-slate-900 tabular-nums dark:text-slate-100 sm:text-3xl">
      <NumeroAnimado :valor="valor" :formato="formato" />
    </p>
    <p v-if="delta" class="mt-2 flex items-center gap-1.5 text-xs font-medium"
       :class="delta.bom === false ? 'text-amber-600 dark:text-amber-400' : 'text-emerald-600 dark:text-emerald-400'">
      <svg viewBox="0 0 12 12" class="h-2.5 w-2.5 shrink-0" :class="delta.valor < 0 ? 'rotate-180' : ''" fill="currentColor" aria-hidden="true">
        <path d="M6 2l4.5 6h-9z" />
      </svg>
      <span class="tabular-nums">{{ deltaTexto }}</span>
      <span v-if="delta.rotulo" class="font-normal text-slate-500 dark:text-slate-400">{{ delta.rotulo }}</span>
    </p>
    <p v-else-if="detalhe" class="mt-2 text-xs text-slate-500 dark:text-slate-400">{{ detalhe }}</p>
  </div>
</template>
