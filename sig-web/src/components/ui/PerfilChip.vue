<script setup lang="ts">
import { computed } from 'vue'
import type { Papel } from '@/types/api'
import { PERFIL_INFO } from '@/utils/perfis'

const props = defineProps<{
  perfil: Papel
  /** true: chip clicavel (formulario). false: selo de leitura (tabela). */
  selecionavel?: boolean
  selecionado?: boolean
  desabilitado?: boolean
  /** Texto alternativo ao rotulo padrao (ex.: nome vindo da API). */
  rotulo?: string
  /** Dica ao passar o mouse (padrao: a descricao do perfil). Ex.: por que esta bloqueado. */
  dica?: string
}>()

const emit = defineEmits<{ alternar: [] }>()

const info = computed(() => PERFIL_INFO[props.perfil])
const texto = computed(() => props.rotulo ?? info.value.rotulo)
</script>

<template>
  <button
    v-if="selecionavel"
    type="button"
    :aria-pressed="selecionado"
    :disabled="desabilitado"
    :title="dica ?? info.descricao"
    class="group inline-flex min-h-10 items-center gap-2 rounded-full px-3.5 text-sm font-medium ring-1 transition duration-200 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary active:scale-95 disabled:cursor-not-allowed"
    :class="[
      selecionado
        ? [info.selecionado, 'shadow-sm']
        : 'bg-white dark:bg-slate-900 text-slate-700 dark:text-slate-300 ring-slate-200 dark:ring-slate-700 hover:bg-slate-50 dark:hover:bg-slate-800/60 hover:ring-slate-300 dark:hover:ring-slate-600',
      selecionado ? 'disabled:opacity-80' : 'disabled:opacity-40',
    ]"
    @click="emit('alternar')"
  >
    <svg
      v-if="selecionado"
      class="h-4 w-4"
      viewBox="0 0 20 20"
      fill="currentColor"
      aria-hidden="true"
    >
      <path
        fill-rule="evenodd"
        d="M16.7 5.3a1 1 0 0 1 0 1.4l-7.5 7.5a1 1 0 0 1-1.4 0L3.3 9.7a1 1 0 1 1 1.4-1.4l3.8 3.8 6.8-6.8a1 1 0 0 1 1.4 0Z"
        clip-rule="evenodd"
      />
    </svg>
    <span v-else class="h-2 w-2 rounded-full" :class="info.ponto" aria-hidden="true" />
    {{ texto }}
  </button>

  <span
    v-else
    class="inline-flex items-center gap-1.5 whitespace-nowrap badge font-medium"
    :class="info.selo"
  >
    <span class="h-1.5 w-1.5 rounded-full" :class="info.ponto" aria-hidden="true" />
    {{ texto }}
  </span>
</template>
