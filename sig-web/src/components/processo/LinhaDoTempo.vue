<script setup lang="ts">
import { useNow } from '@vueuse/core'
import { computed } from 'vue'
import type { EtapaAtualProcesso, EtapaProcesso } from '@/types/api'
import { formatarDataHora } from '@/utils/format'
import { formatarDuracao, rotuloFluxo } from '@/utils/processo'

/**
 * Linha do tempo (vertical stepper) de um processo: as etapas CONCLUIDAS em ordem cronologica, cada uma com
 * quem despachou, a acao e quanto o processo ficou naquela mesa; no fim, a etapa ATUAL (pendente), que pulsa.
 * Pendente dentro do prazo: ambar. Passou do prazo: vermelho.
 */
const props = defineProps<{ etapas: EtapaProcesso[]; atual: EtapaAtualProcesso }>()

// o tempo parado anda sozinho: atualiza a cada 30 s (nao depende de recarregar a pagina)
const agora = useNow({ interval: 30_000 })

const decorrido = computed(() => Math.max(0, (agora.value.getTime() - Date.parse(props.atual.desde)) / 1000))
const prazo = computed(() => {
  if (!props.atual.prazoFinal) return null
  const resta = (Date.parse(props.atual.prazoFinal) - agora.value.getTime()) / 1000
  return resta >= 0 ? { atrasado: false, texto: `Vence em ${formatarDuracao(resta)}` } : { atrasado: true, texto: `Atrasado há ${formatarDuracao(-resta)}` }
})
const atrasado = computed(() => prazo.value?.atrasado ?? false)

const resumo = computed(() => `${props.etapas.length} ${props.etapas.length === 1 ? 'etapa concluída' : 'etapas concluídas'}`)
</script>

<template>
  <section aria-labelledby="titulo-linha-do-tempo">
    <div class="flex items-baseline justify-between gap-3">
      <h2 id="titulo-linha-do-tempo" class="titulo-secao">Linha do tempo</h2>
      <p class="text-sm text-slate-500 dark:text-slate-400">{{ resumo }}</p>
    </div>

    <ol class="mt-6">
      <!-- ============ etapas concluidas ============ -->
      <li v-for="e in etapas" :key="e.id" class="relative pb-5 pl-12">
        <!-- trecho da linha vertical que liga o ponto desta etapa ao ponto da proxima (esmeralda: ja foi).
             Comeca abaixo do ponto e termina no topo do ponto seguinte (que cobre a ponta): so o espaco entre os cartoes -->
        <span class="absolute left-[15px] top-11 -bottom-3 w-0.5 rounded-full bg-gradient-to-b from-emerald-500 to-emerald-500/40" aria-hidden="true" />
        <!-- ponto: centro alinhado a linha do titulo do cartao (padding 16 + meia linha de 24) -->
        <span
          class="absolute left-0 top-3 z-10 flex h-8 w-8 items-center justify-center rounded-full bg-emerald-500 text-slate-950 shadow-[0_0_0_4px_rgb(16_185_129/0.15)] ring-1 ring-inset ring-white/30"
          aria-hidden="true"
        >
          <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round">
            <path d="m5 12.5 4.5 4.5L19 7.5" />
          </svg>
        </span>

        <article class="vidro rounded-2xl p-4">
          <div class="flex flex-wrap items-center justify-between gap-x-4 gap-y-1">
            <h3 class="text-base font-semibold text-slate-900 dark:text-slate-100">{{ rotuloFluxo(e.mesa) }}</h3>
            <time :datetime="e.despachadoEm" class="text-xs text-slate-500 dark:text-slate-400">{{ formatarDataHora(e.despachadoEm) }}</time>
          </div>
          <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">
            <span class="font-medium text-slate-800 dark:text-slate-200">{{ e.atorNome ?? 'Sistema' }}</span>
            · {{ rotuloFluxo(e.acao) }}
            <span class="text-slate-500 dark:text-slate-400">→</span> {{ rotuloFluxo(e.proximaMesa) }}
          </p>
          <p class="mt-3 inline-flex items-center gap-2 badge badge-sucesso text-sm font-medium">
            <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <circle cx="12" cy="12" r="9" />
              <path d="M12 7v5l3 2" />
            </svg>
            Ficou {{ formatarDuracao(e.tempoNaMesaSegundos) }} nesta mesa
          </p>
        </article>
      </li>

      <!-- ============ etapa atual (pendente) ============ -->
      <li class="relative pl-12" aria-current="step">
        <span class="absolute left-0 top-3 z-10 flex h-8 w-8 items-center justify-center" aria-hidden="true">
          <!-- anel que pulsa (animate-ping respeita "reduzir movimento") -->
          <span class="pointer-events-none absolute inline-flex h-full w-full motion-safe:animate-ping rounded-full opacity-60" :class="atrasado ? 'bg-red-500' : 'bg-amber-400'" />
          <span
            class="relative z-10 flex h-8 w-8 items-center justify-center rounded-full text-slate-950 ring-1 ring-inset ring-white/30"
            :class="atrasado ? 'bg-red-500 shadow-[0_0_18px_2px_rgb(239_68_68/0.5)]' : 'bg-amber-400 shadow-[0_0_18px_2px_rgb(251_191_36/0.45)]'"
          >
            <!-- relogio inteiro, com os ponteiros dentro do aro: nada encosta na borda do circulo -->
            <svg class="h-[18px] w-[18px] shrink-0" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <circle cx="12" cy="12" r="8" />
              <path d="M12 8v4.2l2.6 1.6" />
            </svg>
          </span>
        </span>

        <article
          class="vidro rounded-2xl p-4"
          :class="atrasado ? '!border-red-500/40 shadow-[0_0_0_1px_rgb(239_68_68/0.25)]' : '!border-amber-400/40 shadow-[0_0_0_1px_rgb(251_191_36/0.2)]'"
        >
          <div class="flex flex-wrap items-center justify-between gap-x-4 gap-y-1">
            <h3 class="text-base font-semibold text-slate-900 dark:text-slate-100">{{ rotuloFluxo(atual.mesa) }}</h3>
            <span
              class="badge uppercase tracking-wide"
              :class="atrasado ? 'badge-critico' : 'badge-alerta'"
            >
              {{ atrasado ? 'Atrasado' : 'Pendente' }}
            </span>
          </div>
          <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">{{ rotuloFluxo(atual.status) }}</p>
          <div class="mt-3 flex flex-wrap gap-2 text-sm font-medium">
            <p class="badge" :class="atrasado ? 'badge-critico' : 'badge-alerta'">
              Parado há {{ formatarDuracao(decorrido) }}
            </p>
            <p v-if="prazo" class="rounded-lg bg-slate-900/5 px-2.5 py-1 text-slate-700 ring-1 ring-inset ring-slate-900/10 dark:bg-slate-900 dark:text-slate-300 dark:ring-slate-600">
              {{ prazo.texto }}
            </p>
          </div>
        </article>
      </li>
    </ol>
  </section>
</template>
