<script setup lang="ts">
import { useNotificationStore, type TipoNotificacao } from '@/stores/notificationStore'

const notificacoes = useNotificationStore()

const ESTILO: Record<TipoNotificacao, { caixa: string; icone: string; caminho: string }> = {
  sucesso: {
    caixa: 'ring-emerald-200/80 dark:ring-emerald-500/30',
    icone: 'bg-emerald-100 dark:bg-emerald-500/20 text-emerald-600 dark:text-emerald-400',
    caminho: 'M20 6 9 17l-5-5',
  },
  erro: {
    caixa: 'ring-red-200/80 dark:ring-red-500/30',
    icone: 'bg-red-100 dark:bg-red-500/20 text-red-600 dark:text-red-400',
    caminho: 'M12 8v5M12 16.5h.01M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18Z',
  },
  aviso: {
    caixa: 'ring-amber-200/80 dark:ring-amber-500/30',
    icone: 'bg-amber-100 dark:bg-amber-500/20 text-amber-600 dark:text-amber-400',
    caminho: 'M12 9v4M12 17h.01M10.3 3.9 2.4 17.5A2 2 0 0 0 4.1 20.5h15.8a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0Z',
  },
  info: {
    caixa: 'ring-slate-200/80 dark:ring-slate-500/30',
    icone: 'bg-slate-100 dark:bg-slate-500/20 text-slate-600 dark:text-slate-400',
    caminho: 'M12 11v5M12 7.5h.01M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18Z',
  },
}
</script>

<template>
  <!-- aria-live: leitores de tela anunciam o aviso sem mover o foco -->
  <div
    class="pointer-events-none fixed inset-x-0 top-0 z-50 flex flex-col items-center gap-2 px-3 pt-[calc(env(safe-area-inset-top)+0.75rem)] sm:items-end sm:px-6"
    aria-live="polite"
  >
    <TransitionGroup name="toast">
      <div
        v-for="n in notificacoes.itens"
        :key="n.id"
        :role="n.tipo === 'erro' ? 'alert' : 'status'"
        class="pointer-events-auto w-full max-w-sm vidro-modal rounded-2xl p-3.5 ring-1"
        :class="ESTILO[n.tipo].caixa"
      >
        <div class="flex items-start gap-3">
          <span class="flex h-8 w-8 shrink-0 items-center justify-center rounded-full" :class="ESTILO[n.tipo].icone">
            <svg class="h-4.5 w-4.5" width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <path :d="ESTILO[n.tipo].caminho" />
            </svg>
          </span>
          <div class="min-w-0 flex-1 pt-0.5">
            <p v-if="n.titulo" class="text-sm font-semibold text-slate-900 dark:text-slate-100">{{ n.titulo }}</p>
            <p class="text-sm leading-snug text-slate-600 dark:text-slate-400">{{ n.mensagem }}</p>
          </div>
          <button
            type="button"
            class="-m-2 flex h-11 w-11 shrink-0 items-center justify-center rounded-full text-slate-500 dark:text-slate-400 transition hover:text-slate-700 dark:hover:text-slate-300"
            aria-label="Fechar aviso"
            @click="notificacoes.remover(n.id)"
          >
            <svg class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true">
              <path d="M6 6l12 12M18 6 6 18" />
            </svg>
          </button>
        </div>
      </div>
    </TransitionGroup>
  </div>
</template>

<style scoped>
.toast-enter-active,
.toast-leave-active {
  transition: transform 0.35s cubic-bezier(0.22, 1, 0.36, 1), opacity 0.25s ease;
}
.toast-enter-from {
  opacity: 0;
  transform: translateY(-12px) scale(0.96);
}
.toast-leave-to {
  opacity: 0;
  transform: translateX(24px);
}
.toast-leave-active {
  position: absolute;
}
</style>
