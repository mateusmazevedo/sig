<script setup lang="ts">
import ModalBase from '@/components/ui/ModalBase.vue'

defineProps<{
  aberto: boolean
  titulo: string
  descricao: string
  rotuloConfirmar: string
  carregando?: boolean
  /** Acao destrutiva: botao vermelho. */
  perigo?: boolean
}>()

const emit = defineEmits<{ confirmar: []; cancelar: [] }>()
</script>

<template>
  <ModalBase :aberto="aberto" titulo-id="titulo-confirmar" :persistente="carregando" @fechar="emit('cancelar')">
    <div class="flex items-start gap-4">
      <span
        class="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl ring-1 ring-inset"
        :class="perigo ? 'bg-red-50 dark:bg-red-500/10 text-red-600 dark:text-red-400 ring-red-200 dark:ring-red-500/30' : 'bg-amber-50 dark:bg-amber-500/10 text-amber-600 dark:text-amber-400 ring-amber-200 dark:ring-amber-500/30'"
      >
        <svg class="h-6 w-6" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path d="M12 9v4M12 17h.01" />
          <path d="M10.3 3.9 2.4 17.5A2 2 0 0 0 4.1 20.5h15.8a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0Z" />
        </svg>
      </span>
      <div>
        <h2 id="titulo-confirmar" class="titulo-secao">{{ titulo }}</h2>
        <p class="mt-1.5 text-sm leading-relaxed text-slate-600 dark:text-slate-400">{{ descricao }}</p>
      </div>
    </div>

    <div class="mt-6 flex flex-col-reverse gap-3 sm:flex-row sm:justify-end">
      <button
        type="button"
        class="min-h-12 rounded-xl px-5 text-sm font-semibold text-slate-700 dark:text-slate-300 transition hover:bg-slate-900/5 dark:hover:bg-white/10 disabled:opacity-50"
        :disabled="carregando"
        data-autofocus
        @click="emit('cancelar')"
      >
        Cancelar
      </button>
      <button
        type="button"
        class="inline-flex min-h-12 items-center justify-center gap-2 rounded-xl px-5 text-sm font-semibold text-white shadow-md transition active:scale-[0.98] disabled:opacity-60"
        :class="perigo ? 'bg-red-600 shadow-red-600/25 hover:bg-red-700' : 'bg-slate-900 shadow-slate-900/20 hover:bg-slate-800 dark:bg-slate-100 dark:text-slate-900 dark:hover:bg-white'"
        :disabled="carregando"
        @click="emit('confirmar')"
      >
        <svg v-if="carregando" class="h-4 w-4 animate-spin" viewBox="0 0 24 24" fill="none" aria-hidden="true">
          <circle cx="12" cy="12" r="9" stroke="currentColor" stroke-width="3" opacity="0.3" />
          <path d="M21 12a9 9 0 0 0-9-9" stroke="currentColor" stroke-width="3" stroke-linecap="round" />
        </svg>
        {{ rotuloConfirmar }}
      </button>
    </div>
  </ModalBase>
</template>
