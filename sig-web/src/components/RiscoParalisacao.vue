<script setup lang="ts">
import { computed } from 'vue'
import type { RiscoParalisacaoResumo } from '@/types/api'

const props = defineProps<{
  /** Faixas JA SEPARADAS pelo backend (nenhum contrato conta duas vezes). */
  risco: RiscoParalisacaoResumo | null
  carregando?: boolean
  erro?: boolean
}>()

const emit = defineEmits<{
  /** O gestor tocou numa faixa: 30, 60 ou 90 (dias). */
  abrir: [faixa: 30 | 60 | 90]
  tentarNovamente: []
}>()

interface Faixa {
  dias: 30 | 60 | 90
  titulo: string
  quantidade: number
  classes: string
}

const faixas = computed<Faixa[]>(() => {
  const r = props.risco
  if (!r) return []
  const f30 = r.ate30Dias
  const f60 = r.de31a60Dias
  const f90 = r.de61a90Dias
  const estilo = (qtd: number, ativo: string) =>
    qtd === 0 ? 'bg-white dark:bg-slate-900 text-slate-500 dark:text-slate-400 border border-slate-200 dark:border-slate-700' : ativo
  return [
    { dias: 30, titulo: 'Até 30 dias', quantidade: f30, classes: estilo(f30, 'bg-red-700 text-white') },
    { dias: 60, titulo: '31 a 60 dias', quantidade: f60, classes: estilo(f60, 'bg-orange-400 dark:bg-orange-400/90 text-orange-950') },
    { dias: 90, titulo: '61 a 90 dias', quantidade: f90, classes: estilo(f90, 'bg-orange-200 dark:bg-orange-400/20 text-orange-950 dark:text-orange-100') },
  ]
})

const total = computed(() => props.risco?.total ?? 0)
const vencidos = computed(() => props.risco?.vencidosSemEncerramento ?? 0)
const plural = (n: number, um: string, varios: string) => (n === 1 ? um : varios)
</script>

<template>
  <section aria-labelledby="titulo-risco" class="cartao">
    <p class="rotulo-secao">Contratos</p>
    <div class="mt-2 flex flex-wrap items-baseline justify-between gap-x-3">
      <h2 id="titulo-risco" class="titulo-secao">Risco de paralisação</h2>
      <p v-if="risco" class="text-sm font-medium text-slate-700 dark:text-slate-300">
        {{ total }} {{ plural(total, 'contrato', 'contratos') }} em 90 dias
      </p>
    </div>
    <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">Contratos vigentes que terminam sem renovação.</p>

    <div v-if="carregando && !risco" class="mt-5 grid grid-cols-3 gap-3" aria-busy="true">
      <div v-for="n in 3" :key="n" class="h-24 animate-pulse rounded-xl bg-slate-100 dark:bg-slate-800" />
    </div>

    <div v-else-if="erro" class="mt-4 rounded-xl bg-slate-50 dark:bg-slate-900 p-4 text-center">
      <p class="text-sm text-slate-700 dark:text-slate-300">Não foi possível carregar os alertas.</p>
      <button
        type="button"
        class="mt-2 min-h-11 rounded-lg px-4 text-sm font-semibold text-primary underline"
        @click="emit('tentarNovamente')"
      >
        Tentar novamente
      </button>
    </div>

    <template v-else-if="risco">
      <!-- contrato que ja passou da data e segue "vigente": o mais grave, por isso fica no topo -->
      <div
        v-if="vencidos > 0"
        role="alert"
        class="mt-4 flex items-start gap-3 rounded-xl bg-red-50 dark:bg-red-500/10 p-3 text-red-900 dark:text-red-200 ring-1 ring-red-200 dark:ring-red-500/30"
      >
        <svg class="mt-0.5 h-5 w-5 shrink-0" viewBox="0 0 20 20" fill="currentColor" aria-hidden="true">
          <path
            fill-rule="evenodd"
            d="M8.485 2.495c.673-1.167 2.357-1.167 3.03 0l6.28 10.875c.673 1.167-.17 2.625-1.516 2.625H3.72c-1.347 0-2.189-1.458-1.515-2.625L8.485 2.495ZM10 6a.75.75 0 0 1 .75.75v3.5a.75.75 0 0 1-1.5 0v-3.5A.75.75 0 0 1 10 6Zm0 9a1 1 0 1 0 0-2 1 1 0 0 0 0 2Z"
            clip-rule="evenodd"
          />
        </svg>
        <p class="text-sm font-medium">
          {{ vencidos }} {{ plural(vencidos, 'contrato com prazo já vencido segue', 'contratos com prazo já vencido seguem') }}
          como vigente. Regularize antes de qualquer pagamento.
        </p>
      </div>

      <ul class="mt-5 grid grid-cols-3 gap-3">
        <li v-for="f in faixas" :key="f.dias">
          <button
            type="button"
            class="flex min-h-28 w-full flex-col justify-between rounded-xl p-3.5 text-left shadow-sm transition hover:-translate-y-0.5 hover:shadow-md active:scale-[0.98]"
            :class="f.classes"
            :aria-label="`${f.quantidade} ${plural(f.quantidade, 'contrato vence', 'contratos vencem')} em ${f.titulo.toLowerCase()}`"
            @click="emit('abrir', f.dias)"
          >
            <span class="text-xs font-semibold uppercase tracking-wide">{{ f.titulo }}</span>
            <span class="text-4xl font-bold leading-none">{{ f.quantidade }}</span>
            <span class="text-xs">{{ f.quantidade === 0 ? 'Nenhum' : plural(f.quantidade, 'contrato', 'contratos') }}</span>
          </button>
        </li>
      </ul>

      <p v-if="total === 0 && vencidos === 0" class="mt-3 text-center text-sm text-green-800 dark:text-green-300">
        Nenhum contrato em risco nos próximos 90 dias.
      </p>
    </template>
  </section>
</template>
