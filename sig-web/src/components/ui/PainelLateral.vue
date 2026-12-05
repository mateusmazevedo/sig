<script setup lang="ts">
import { ref, toRef } from 'vue'
import { useDialogo } from '@/composables/useDialogo'

/** Slide-over (drawer) lateral com fundo desfocado. Cabecalho e rodape fixos; o miolo rola. */
const props = defineProps<{
  aberto: boolean
  titulo: string
  subtitulo?: string
  persistente?: boolean
}>()

const emit = defineEmits<{ fechar: [] }>()

const painel = ref<HTMLElement | null>(null)
useDialogo(toRef(props, 'aberto'), painel, () => emit('fechar'), () => props.persistente === true)
</script>

<template>
  <Teleport to="body">
    <Transition name="lateral">
      <div v-if="aberto" class="fixed inset-0 z-40">
        <div
          class="lateral-fundo absolute inset-0 bg-slate-950/50 backdrop-blur-sm"
          aria-hidden="true"
          @click="!persistente && emit('fechar')"
        />

        <aside
          ref="painel"
          role="dialog"
          aria-modal="true"
          aria-labelledby="titulo-painel-lateral"
          tabindex="-1"
          class="lateral-painel absolute inset-y-0 right-0 flex w-full max-w-md flex-col vidro-modal focus:outline-none"
        >
          <header class="flex items-start justify-between gap-4 border-b border-slate-900/[0.06] dark:border-white/10 px-6 pb-5 pt-[calc(env(safe-area-inset-top)+1.25rem)]">
            <div class="min-w-0">
              <h2 id="titulo-painel-lateral" class="titulo-secao">{{ titulo }}</h2>
              <p v-if="subtitulo" class="mt-0.5 text-sm text-slate-600 dark:text-slate-400">{{ subtitulo }}</p>
            </div>
            <button
              type="button"
              class="-mr-2 flex h-11 w-11 shrink-0 items-center justify-center rounded-full text-slate-500 dark:text-slate-400 transition hover:bg-slate-900/5 dark:hover:bg-white/10 hover:text-slate-900 dark:hover:text-slate-100"
              aria-label="Fechar painel"
              @click="emit('fechar')"
            >
              <svg class="h-5 w-5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true">
                <path d="M6 6l12 12M18 6 6 18" />
              </svg>
            </button>
          </header>

          <div class="flex-1 overflow-y-auto px-6 py-6">
            <slot />
          </div>

          <footer
            v-if="$slots.rodape"
            class="border-t border-slate-900/[0.06] dark:border-white/10 bg-white dark:bg-slate-900/50 px-6 pb-[calc(env(safe-area-inset-bottom)+1rem)] pt-4"
          >
            <slot name="rodape" />
          </footer>
        </aside>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.lateral-enter-active,
.lateral-leave-active {
  transition: opacity 0.3s ease;
}
.lateral-enter-active .lateral-painel,
.lateral-leave-active .lateral-painel {
  transition: transform 0.38s cubic-bezier(0.22, 1, 0.36, 1);
}
.lateral-enter-from,
.lateral-leave-to {
  opacity: 0;
}
.lateral-enter-from .lateral-painel,
.lateral-leave-to .lateral-painel {
  transform: translateX(100%);
}
</style>
