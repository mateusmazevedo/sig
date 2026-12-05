<script setup lang="ts">
import { useCarrinhoAssinatura } from '@/stores/carrinhoAssinatura'
import { formatarMoeda } from '@/utils/format'

/**
 * Carrinho de assinatura: barra fixa, em vidro, que aparece assim que o primeiro processo e enfileirado.
 * Mostra quantos entraram nesta sessao e o total em jogo; o toque abre a revisao do lote.
 */
const emit = defineEmits<{ abrir: [] }>()
const carrinho = useCarrinhoAssinatura()
</script>

<template>
  <Transition name="barra-carrinho">
    <div
      v-if="carrinho.quantidade > 0"
      class="fixed inset-x-0 bottom-0 z-30 px-4 pb-[calc(env(safe-area-inset-bottom)+1rem)]"
    >
      <button
        type="button"
        class="vidro-modal mx-auto flex w-full max-w-md items-center gap-4 rounded-2xl p-3 pl-3 text-left shadow-2xl shadow-black/40 transition hover:brightness-110 active:scale-[0.99]"
        :aria-label="`Revisar o lote: ${carrinho.quantidade} processos, total ${formatarMoeda(carrinho.total)}`"
        @click="emit('abrir')"
      >
        <span class="relative flex h-12 w-12 shrink-0 items-center justify-center rounded-xl bg-[#1351b4] shadow-lg shadow-[#1351b4]/40 ring-1 ring-inset ring-white/20">
          <!-- a key nova a cada mudanca faz o numero pulsar -->
          <span :key="carrinho.quantidade" class="sig-pulso text-lg font-bold tabular-nums text-white">{{ carrinho.quantidade }}</span>
        </span>

        <span class="min-w-0 flex-1">
          <span class="block truncate text-[11px] font-semibold uppercase tracking-[0.14em] text-slate-500 dark:text-slate-400">
            Para assinar
          </span>
          <span class="block whitespace-nowrap text-base font-bold tabular-nums text-slate-900 dark:text-slate-50">
            {{ formatarMoeda(carrinho.total) }}
          </span>
        </span>

        <span class="shrink-0 rounded-xl bg-emerald-400 px-4 py-2.5 text-sm font-semibold text-slate-950 shadow-brilho-emerald">
          Revisar
        </span>
      </button>
    </div>
  </Transition>
</template>

<style scoped>
.barra-carrinho-enter-active,
.barra-carrinho-leave-active {
  transition: opacity 0.28s ease, transform 0.38s cubic-bezier(0.22, 1, 0.36, 1);
}
.barra-carrinho-enter-from,
.barra-carrinho-leave-to {
  opacity: 0;
  transform: translateY(24px);
}
</style>
