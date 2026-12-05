<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{
  /** Base 0. */
  pagina: number
  totalPaginas: number
  total: number
  tamanho: number
  desabilitado?: boolean
}>()

const emit = defineEmits<{ mudar: [pagina: number] }>()

const de = computed(() => (props.total === 0 ? 0 : props.pagina * props.tamanho + 1))
const ate = computed(() => Math.min(props.total, (props.pagina + 1) * props.tamanho))

/** Janela de ate 5 paginas, com reticencias: 1 … 4 5 6 … 12 */
const paginas = computed<(number | '…')[]>(() => {
  const n = props.totalPaginas
  const atual = props.pagina
  if (n <= 7) return Array.from({ length: n }, (_, i) => i)
  const janela = new Set([0, n - 1, atual - 1, atual, atual + 1])
  const ordenadas = [...janela].filter((p) => p >= 0 && p < n).sort((a, b) => a - b)
  const saida: (number | '…')[] = []
  ordenadas.forEach((p, i) => {
    if (i > 0 && p - ordenadas[i - 1]! > 1) saida.push('…')
    saida.push(p)
  })
  return saida
})

const botao =
  'flex h-10 min-w-10 items-center justify-center rounded-xl px-3 text-sm font-medium transition focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary disabled:cursor-not-allowed disabled:opacity-40'
</script>

<template>
  <nav class="flex flex-col items-center justify-between gap-3 sm:flex-row" aria-label="Paginação">
    <p class="text-sm text-slate-600 dark:text-slate-400" aria-live="polite">
      <template v-if="total > 0">
        Mostrando <span class="font-semibold text-slate-900 dark:text-slate-100">{{ de }}–{{ ate }}</span> de
        <span class="font-semibold text-slate-900 dark:text-slate-100">{{ total }}</span>
      </template>
      <template v-else>Nenhum registro</template>
    </p>

    <div v-if="totalPaginas > 1" class="flex items-center gap-1">
      <button
        type="button"
        :class="[botao, 'text-slate-600 dark:text-slate-400 hover:bg-slate-100 dark:hover:bg-slate-800']"
        :disabled="desabilitado || pagina === 0"
        aria-label="Página anterior"
        @click="emit('mudar', pagina - 1)"
      >
        <svg class="h-4 w-4" viewBox="0 0 20 20" fill="currentColor" aria-hidden="true">
          <path fill-rule="evenodd" d="M12.7 4.3a1 1 0 0 1 0 1.4L8.4 10l4.3 4.3a1 1 0 0 1-1.4 1.4l-5-5a1 1 0 0 1 0-1.4l5-5a1 1 0 0 1 1.4 0Z" clip-rule="evenodd" />
        </svg>
      </button>

      <!-- numeros: so a partir de telas maiores; no celular basta "Página x de y" -->
      <template v-for="(p, i) in paginas" :key="`${p}-${i}`">
        <span v-if="p === '…'" class="hidden px-1 text-slate-500 dark:text-slate-400 sm:inline" aria-hidden="true">…</span>
        <button
          v-else
          type="button"
          :class="[
            botao,
            'hidden sm:flex',
            p === pagina ? 'bg-primary text-primary-contrast shadow-sm' : 'text-slate-700 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800',
          ]"
          :disabled="desabilitado"
          :aria-current="p === pagina ? 'page' : undefined"
          :aria-label="`Página ${p + 1}`"
          @click="emit('mudar', p)"
        >
          {{ p + 1 }}
        </button>
      </template>
      <span class="px-3 text-sm font-medium text-slate-700 dark:text-slate-300 sm:hidden">{{ pagina + 1 }} de {{ totalPaginas }}</span>

      <button
        type="button"
        :class="[botao, 'text-slate-600 dark:text-slate-400 hover:bg-slate-100 dark:hover:bg-slate-800']"
        :disabled="desabilitado || pagina >= totalPaginas - 1"
        aria-label="Próxima página"
        @click="emit('mudar', pagina + 1)"
      >
        <svg class="h-4 w-4" viewBox="0 0 20 20" fill="currentColor" aria-hidden="true">
          <path fill-rule="evenodd" d="M7.3 15.7a1 1 0 0 1 0-1.4L11.6 10 7.3 5.7a1 1 0 0 1 1.4-1.4l5 5a1 1 0 0 1 0 1.4l-5 5a1 1 0 0 1-1.4 0Z" clip-rule="evenodd" />
        </svg>
      </button>
    </div>
  </nav>
</template>
