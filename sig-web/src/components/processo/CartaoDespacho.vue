<script setup lang="ts">
import { computed } from 'vue'
import type { ItemDespacho, NivelRisco } from '@/types/api'
import { formatarMoeda } from '@/utils/format'

/**
 * Card de um processo na fila de despacho.
 *  - arrasto:  deslocamento horizontal JA com a resistencia aplicada (px; negativo = esquerda);
 *  - progresso: distancia do dedo em relacao ao limiar de decisao, de -1 (devolver) a 1 (enfileirar);
 *  - bloqueadoDireita / bloqueadoEsquerda: a acao daquele lado esta barrada (ex.: Escudo de Risco VERMELHO).
 * Os selos aparecem conforme o progresso, sem liga/desliga: a opacidade acompanha o dedo.
 */
const props = defineProps<{
  item: ItemDespacho
  arrasto: number
  progresso: number
  bloqueadoDireita: boolean
  bloqueadoEsquerda: boolean
  arrastando: boolean
}>()

const SEMAFORO: Record<NivelRisco, { rotulo: string; faixa: string; anel: string; ponto: string; texto: string }> = {
  VERDE: {
    rotulo: 'Sem alertas',
    faixa: 'from-emerald-400/20 to-transparent',
    anel: 'ring-emerald-400/30',
    ponto: 'bg-emerald-400',
    texto: 'text-emerald-600 dark:text-emerald-300',
  },
  AMARELO: {
    rotulo: 'Atenção',
    faixa: 'from-amber-400/20 to-transparent',
    anel: 'ring-amber-400/40',
    ponto: 'bg-amber-400',
    texto: 'text-amber-700 dark:text-amber-300',
  },
  VERMELHO: {
    rotulo: 'Bloqueio do Escudo',
    faixa: 'from-red-500/25 to-transparent',
    anel: 'ring-red-500/50',
    ponto: 'bg-red-500',
    texto: 'text-red-600 dark:text-red-400',
  },
}

const semaforo = computed(() => SEMAFORO[props.item.risco.nivel])
const primeiroAchado = computed(() => props.item.risco.achados[0] ?? null)

const clamp = (v: number, min: number, max: number) => Math.min(Math.max(v, min), max)

/** Descarte de carta: inclina no sentido do arrasto e perde um pouco de opacidade ao se afastar. */
const estiloCartao = computed(() => {
  const rotacao = clamp(props.arrasto / 22, -8, 8)
  const opacidade = 1 - clamp(Math.abs(props.arrasto) / 420, 0, 1) * 0.3
  return {
    transform: `translate3d(${props.arrasto}px, 0, 0) rotate(${rotacao}deg)`,
    opacity: String(opacidade),
    // durante o toque: resposta imediata. Ao soltar: volta com um quique (overshoot), como uma carta solta na mesa
    transition: props.arrastando
      ? 'none'
      : 'transform 520ms cubic-bezier(0.34, 1.56, 0.64, 1), opacity 260ms ease-out',
    touchAction: 'pan-y',
  }
})

const forcaDireita = computed(() => clamp(props.progresso, 0, 1))
const forcaEsquerda = computed(() => clamp(-props.progresso, 0, 1))

/** Opacidade do selo: proporcional a distancia (sem transicao durante o toque, para acompanhar o dedo). */
const estiloSelo = (forca: number) => ({
  opacity: String(forca),
  transform: `rotate(${-7 + (1 - forca) * 4}deg) scale(${0.85 + forca * 0.15})`,
  transition: props.arrastando ? 'none' : 'opacity 200ms ease-out, transform 200ms ease-out',
})

const estiloTinta = computed(() => ({
  opacity: String(props.progresso >= 0 ? forcaDireita.value * 0.14 : forcaEsquerda.value * 0.14),
  transition: props.arrastando ? 'none' : 'opacity 200ms ease-out',
}))
</script>

<template>
  <article
    class="vidro-modal relative mx-auto flex w-full max-w-md flex-col overflow-hidden rounded-3xl p-6 shadow-2xl shadow-black/30 sm:p-7"
    :style="estiloCartao"
    :aria-label="`Processo ${item.numero}: ${item.assunto}`"
  >
    <!-- Faixa do semaforo: o estado do Escudo de Risco e a primeira coisa que se ve -->
    <div
      class="pointer-events-none absolute inset-x-0 top-0 h-40 bg-gradient-to-b"
      :class="semaforo.faixa"
      aria-hidden="true"
    />

    <div class="relative flex items-center justify-between gap-3">
      <span class="inline-flex items-center gap-2 rounded-full bg-white px-3 py-1 text-xs font-semibold ring-1 ring-inset ring-slate-900/10 dark:bg-slate-950/60 dark:ring-slate-600" :class="semaforo.texto">
        <span class="relative flex h-2.5 w-2.5" aria-hidden="true">
          <span v-if="item.risco.nivel !== 'VERDE'" class="absolute inline-flex h-full w-full animate-ping rounded-full opacity-60" :class="semaforo.ponto" />
          <span class="relative inline-flex h-2.5 w-2.5 rounded-full" :class="semaforo.ponto" />
        </span>
        {{ semaforo.rotulo }}
      </span>
      <span class="text-xs font-medium text-slate-500 dark:text-slate-400">
        Processo {{ item.numero }}
        <span v-if="item.prioridade === 'VIP'" class="ml-1 rounded bg-slate-900/10 px-1.5 py-0.5 text-[10px] font-semibold tracking-wide dark:bg-white/10">VIP</span>
      </span>
    </div>

    <div class="relative mt-8">
      <p class="rotulo-secao">{{ item.tipo === 'ADITIVO' ? 'Aditivo contratual' : item.tipo }}</p>
      <h2 class="mt-2 text-xl font-semibold leading-snug text-slate-900 dark:text-slate-50 sm:text-2xl">
        {{ item.assunto }}
      </h2>
      <p v-if="item.contrato" class="mt-2 line-clamp-3 text-sm text-slate-600 dark:text-slate-400">
        {{ item.contrato.objeto }}
      </p>
    </div>

    <div class="relative mt-7 rounded-2xl bg-white/60 p-5 ring-1 ring-inset ring-slate-200 dark:bg-slate-900 dark:ring-slate-600">
      <p class="rotulo-secao">Em jogo</p>
      <p class="mt-1 text-3xl font-bold tracking-tight tabular-nums text-slate-900 dark:text-white sm:text-4xl">
        {{ item.valor == null ? 'Sem valor informado' : formatarMoeda(item.valor) }}
      </p>
      <p v-if="item.contrato" class="mt-2 text-sm text-slate-600 dark:text-slate-400">
        Contrato {{ item.contrato.numero }} · {{ item.contrato.fornecedor }}
      </p>
    </div>

    <!-- Achado principal do Escudo: o porque do semaforo, em uma frase -->
    <div v-if="primeiroAchado" class="relative mt-4 rounded-2xl p-4 ring-1 ring-inset" :class="[semaforo.faixa, semaforo.anel]">
      <p class="text-sm font-semibold text-slate-900 dark:text-slate-100">{{ primeiroAchado.titulo }}</p>
      <p class="mt-1 text-sm leading-relaxed text-slate-700 dark:text-slate-300">{{ primeiroAchado.detalhe }}</p>
      <p class="mt-2 text-xs text-slate-500 dark:text-slate-400">{{ primeiroAchado.fundamento }}</p>
    </div>

    <p class="relative mt-auto pt-6 text-xs text-slate-500 dark:text-slate-400" :class="item.atrasado ? 'font-semibold text-red-600 dark:text-red-400' : ''">
      {{ item.atrasado ? 'Prazo vencido' : 'Dentro do prazo' }} · {{ item.statusAtual.replaceAll('_', ' ').toLowerCase() }} · {{ item.mesaAtual.toLowerCase() }}
    </p>

    <!-- Tinta do gesto: a cor do lado para onde o card esta indo, que cresce com a distancia -->
    <div
      class="pointer-events-none absolute inset-0 rounded-3xl"
      :class="progresso >= 0 ? (bloqueadoDireita ? 'bg-red-500' : 'bg-emerald-500') : 'bg-rose-500'"
      :style="estiloTinta"
      aria-hidden="true"
    />

    <!-- Selo ENFILEIRAR (direita, canto superior esquerdo) -->
    <div
      v-if="!bloqueadoDireita"
      class="pointer-events-none absolute left-5 top-14 rounded-2xl border-4 border-emerald-400 bg-slate-950/40 px-4 py-2 text-2xl font-black tracking-widest text-emerald-300 backdrop-blur-sm"
      :style="estiloSelo(forcaDireita)"
      aria-hidden="true"
    >
      ENFILEIRAR
    </div>

    <!-- Selo de bloqueio (direita, Escudo de Risco vermelho): o borrachao aparece no lugar do ENFILEIRAR -->
    <div
      v-else
      class="pointer-events-none absolute left-4 right-4 top-14 flex items-center justify-center gap-2 rounded-2xl border-4 border-red-500 bg-slate-950/60 px-4 py-2 text-center text-lg font-black tracking-wide text-red-300 backdrop-blur-sm"
      :style="estiloSelo(forcaDireita)"
      aria-hidden="true"
    >
      <svg class="h-5 w-5 shrink-0" viewBox="0 0 20 20" fill="currentColor" aria-hidden="true">
        <path fill-rule="evenodd" d="M10 2a4 4 0 0 0-4 4v2H5a2 2 0 0 0-2 2v6a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-6a2 2 0 0 0-2-2h-1V6a4 4 0 0 0-4-4Zm2 6V6a2 2 0 1 0-4 0v2h4Z" clip-rule="evenodd" />
      </svg>
      BLOQUEADO PELO ESCUDO DE RISCO
    </div>

    <!-- Selo DEVOLVER (esquerda, canto superior direito) -->
    <div
      class="pointer-events-none absolute right-5 top-14 rounded-2xl border-4 px-4 py-2 text-2xl font-black tracking-widest backdrop-blur-sm"
      :class="bloqueadoEsquerda ? 'border-slate-400 bg-slate-950/50 text-slate-300' : 'border-rose-400 bg-slate-950/40 text-rose-300'"
      :style="estiloSelo(forcaEsquerda)"
      aria-hidden="true"
    >
      DEVOLVER
    </div>
  </article>
</template>
