<script setup lang="ts">
import { computed } from 'vue'
import type { DashboardResumo } from '@/types/api'

/** Volume de despachos do mes: processos que o gabinete autorizou no mes vigente (dado real da API). */
const props = defineProps<{
  volume: DashboardResumo['volumeDespachosMes'] | null
  carregando?: boolean
  erro?: boolean
}>()

const nomeDoMes = computed(() => {
  if (!props.volume) return ''
  const [ano, mes] = props.volume.mes.split('-').map(Number)
  return new Date(ano, mes - 1, 1).toLocaleDateString('pt-BR', { month: 'long' })
})
</script>

<template>
  <section aria-labelledby="titulo-volume" class="cartao flex min-h-64 flex-col">
    <p class="rotulo-secao">Despachos</p>
    <h2 id="titulo-volume" class="mt-2 titulo-secao">Volume de despachos do mês</h2>
    <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">Processos autorizados pelo gabinete neste mês, sem os que ficaram de fora do lote.</p>

    <!-- carregando: skeleton de vidro, discreto -->
    <div v-if="carregando && !volume" class="mt-8 flex flex-1 flex-col gap-3" aria-busy="true">
      <div class="h-14 w-40 animate-pulse rounded-xl bg-slate-50 ring-1 ring-inset ring-slate-200  dark:bg-slate-900 dark:ring-slate-600" />
      <div class="h-4 w-56 animate-pulse rounded-full bg-slate-50 ring-1 ring-inset ring-slate-200  dark:bg-slate-900 dark:ring-slate-600" />
    </div>

    <div v-else-if="erro && !volume" class="mt-6 rounded-xl bg-slate-50 p-4 text-sm text-slate-700 dark:bg-slate-900 dark:text-slate-300">
      Não foi possível carregar o volume de despachos.
    </div>

    <div v-else-if="volume" class="mt-8 flex flex-1 flex-col justify-end">
      <p class="text-5xl font-bold tabular-nums tracking-tight text-slate-900 dark:text-slate-50">{{ volume.processos }}</p>
      <p class="mt-2 text-sm text-slate-700 dark:text-slate-300">
        {{ volume.processos === 1 ? 'processo autorizado' : 'processos autorizados' }} em {{ nomeDoMes }}
      </p>
    </div>
  </section>
</template>
