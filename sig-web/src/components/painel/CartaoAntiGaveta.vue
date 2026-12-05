<script setup lang="ts">
import { computed } from 'vue'
import type { AlertaAntiGavetaItem, AlertasAntiGaveta, ResumoAntiGaveta } from '@/types/api'
import { rotuloDoPerfil } from '@/utils/perfis'
import { formatarDataHora } from '@/utils/format'
import { rotuloFluxo } from '@/utils/processo'

/**
 * Processos travados: o que o Anti-Gaveta cobrou e se a cobranca ja chegou ao canal (dado real da API).
 * Mostra as cobrancas mais recentes; o numero grande e quantos processos continuam parados na mesma passagem.
 */
const props = defineProps<{
  /** Lista nominal (com processos). Pode faltar: offline ou erro, e a nao ser que a lista chegue, so o resumo aparece. */
  dados: AlertasAntiGaveta | null
  /** Contagens agregadas, em cache no service worker. Mostradas quando a lista nominal nao esta disponivel. */
  resumo?: ResumoAntiGaveta | null
  carregando?: boolean
  erro?: boolean
}>()

const MAXIMO_NA_LISTA = 5

/** Os tres numeros: da lista quando ela chegou; senao, do resumo (ultimo carregamento). */
const contagens = computed<ResumoAntiGaveta | null>(() => props.dados ?? props.resumo ?? null)
const itens = computed<AlertaAntiGavetaItem[]>(() => (props.dados?.itens ?? []).slice(0, MAXIMO_NA_LISTA))
const temFalha = computed(() => (props.dados?.itens ?? []).some((i) => i.situacaoEntrega === 'COM_ERRO'))

const SITUACAO: Record<AlertaAntiGavetaItem['situacaoEntrega'], { rotulo: string; classe: string }> = {
  ENTREGUE: { rotulo: 'Entregue', classe: 'badge-sucesso' },
  PENDENTE: { rotulo: 'Na fila', classe: 'badge-alerta' },
  COM_ERRO: { rotulo: 'Sem envio', classe: 'badge-critico' },
}
</script>

<template>
  <section aria-labelledby="titulo-anti-gaveta" class="cartao flex min-h-64 flex-col">
    <p class="rotulo-secao">Motor Anti-Gaveta</p>
    <h2 id="titulo-anti-gaveta" class="mt-2 titulo-secao">Processos travados</h2>
    <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">Processos parados além do prazo de cada mesa, com a cobrança que já saiu.</p>

    <!-- carregando: skeleton de vidro, discreto -->
    <div v-if="carregando && !contagens" class="mt-6 space-y-3" aria-busy="true">
      <div class="h-16 animate-pulse rounded-xl bg-slate-50 ring-1 ring-inset ring-slate-200  dark:bg-slate-900 dark:ring-slate-600" />
      <div class="h-12 animate-pulse rounded-xl bg-slate-50 ring-1 ring-inset ring-slate-200  dark:bg-slate-900 dark:ring-slate-600" />
    </div>

    <div v-else-if="erro && !contagens" class="mt-6 rounded-xl bg-slate-50 p-4 text-sm text-slate-700 dark:bg-slate-900 dark:text-slate-300">
      Não foi possível carregar os processos travados.
    </div>

    <template v-else-if="contagens">
      <dl class="mt-6 grid grid-cols-3 gap-2 sm:gap-3">
        <div class="rounded-xl bg-slate-50 p-3 ring-1 ring-inset ring-slate-200 dark:bg-slate-900 dark:ring-slate-600">
          <dt class="text-[11px] font-semibold uppercase tracking-wide text-slate-500 dark:text-slate-400">Travados</dt>
          <dd class="mt-1 text-2xl font-bold tabular-nums text-slate-900 dark:text-slate-50">{{ contagens.processosTravados }}</dd>
        </div>
        <div class="rounded-xl bg-slate-50 p-3 ring-1 ring-inset ring-slate-200 dark:bg-slate-900 dark:ring-slate-600">
          <dt class="text-[11px] font-semibold uppercase tracking-wide text-slate-500 dark:text-slate-400">Cobranças em 24 h</dt>
          <dd class="mt-1 text-2xl font-bold tabular-nums text-slate-900 dark:text-slate-50">{{ contagens.cobrancas24h }}</dd>
        </div>
        <div
          class="rounded-xl p-3 ring-1 ring-inset"
          :class="contagens.aguardandoEntrega > 0 || temFalha ? 'bg-amber-400/10 ring-amber-400/30' : 'bg-slate-50 ring-slate-200 dark:bg-slate-900 dark:ring-slate-600'"
        >
          <dt class="text-[11px] font-semibold uppercase tracking-wide text-slate-500 dark:text-slate-400">Aguardando envio</dt>
          <dd class="mt-1 text-2xl font-bold tabular-nums text-slate-900 dark:text-slate-50">{{ contagens.aguardandoEntrega }}</dd>
        </div>
      </dl>

      <!-- sem lista nominal (offline ou falha): so os totais, com a data do ultimo carregamento -->
      <p v-if="!dados" class="mt-6 rounded-xl bg-slate-50 p-4 text-sm text-slate-700 dark:bg-slate-900 dark:text-slate-300">
        Os totais são do último carregamento. A lista de processos aparece quando houver conexão.
      </p>

      <!-- nada travado: estado vazio que tranquiliza, sem parecer erro -->
      <div v-else-if="itens.length === 0" class="mt-6 flex flex-1 items-center gap-3 rounded-xl bg-emerald-500/10 p-4 text-sm text-emerald-800 ring-1 ring-inset ring-emerald-500/20 dark:text-emerald-200">
        <svg class="h-5 w-5 shrink-0" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <circle cx="12" cy="12" r="9" />
          <path d="m8.5 12.5 2.5 2.5 4.5-5" />
        </svg>
        Nenhum processo travado. Quando um processo passar do prazo da mesa, a cobrança aparece aqui.
      </div>

      <ul v-else-if="dados" class="mt-6 space-y-2" aria-label="Cobranças recentes do Anti-Gaveta">
        <li
          v-for="i in itens"
          :key="i.disparoId"
          class="flex flex-wrap items-start justify-between gap-x-4 gap-y-2 rounded-xl bg-slate-50 p-3 ring-1 ring-inset ring-slate-200 dark:bg-slate-900 dark:ring-slate-600"
        >
          <div class="min-w-0">
            <p class="text-sm font-semibold text-slate-900 dark:text-slate-100">
              Processo {{ i.numero }}
              <span class="font-normal text-slate-500 dark:text-slate-400">· {{ rotuloFluxo(i.mesa) }}</span>
            </p>
            <p class="mt-0.5 text-xs text-slate-600 dark:text-slate-400">
              Cobrança para {{ rotuloDoPerfil(i.papelCobrado) }} · {{ i.horasLimite }} h de limite · {{ formatarDataHora(i.disparadoEm) }}
            </p>
            <p v-if="i.situacaoEntrega === 'COM_ERRO' && i.motivoErro" class="mt-1 text-xs font-medium text-red-700 dark:text-red-300">
              {{ i.motivoErro }}
            </p>
          </div>
          <div class="flex flex-wrap items-center gap-1.5">
            <span v-if="!i.aindaNaMesa" class="badge badge-neutro text-[11px]">
              Já saiu da mesa
            </span>
            <span class="badge text-[11px]" :class="SITUACAO[i.situacaoEntrega].classe">
              {{ SITUACAO[i.situacaoEntrega].rotulo }}
            </span>
          </div>
        </li>
      </ul>
    </template>
  </section>
</template>
