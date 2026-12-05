<script setup lang="ts">
import { useModoCor } from '@/composables/useModoCor'

/** Alternador claro/escuro: Sol e Lua trocam com giro e escala suaves. */
withDefaults(defineProps<{ variante?: 'neutro' | 'sobre-cor' }>(), { variante: 'neutro' })

const { escuro, alternar } = useModoCor()
</script>

<template>
  <button
    type="button"
    role="switch"
    :aria-checked="escuro"
    aria-label="Modo escuro"
    :title="escuro ? 'Mudar para o modo claro' : 'Mudar para o modo escuro'"
    class="relative flex h-14 w-14 shrink-0 items-center justify-center rounded-full transition-colors duration-300 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
    :class="
      variante === 'sobre-cor'
        ? 'bg-white/15 text-primary-contrast hover:bg-white/25 dark:text-slate-100'
        : 'text-slate-600 hover:bg-slate-900/5 dark:text-slate-300 dark:hover:bg-white/10'
    "
    @click="alternar()"
  >
    <span class="relative h-7 w-7">
      <!-- sol: visivel no modo claro -->
      <svg
        class="absolute inset-0 h-7 w-7 transition-all duration-500 ease-[cubic-bezier(0.34,1.56,0.64,1)]"
        :class="escuro ? 'rotate-90 scale-0 opacity-0' : 'rotate-0 scale-100 opacity-100'"
        viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"
      >
        <circle cx="12" cy="12" r="4" />
        <path d="M12 2.5v2M12 19.5v2M4.6 4.6 6 6M18 18l1.4 1.4M2.5 12h2M19.5 12h2M4.6 19.4 6 18M18 6l1.4-1.4" />
      </svg>
      <!-- lua: visivel no modo escuro -->
      <svg
        class="absolute inset-0 h-7 w-7 transition-all duration-500 ease-[cubic-bezier(0.34,1.56,0.64,1)]"
        :class="escuro ? 'rotate-0 scale-100 opacity-100' : '-rotate-90 scale-0 opacity-0'"
        viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"
      >
        <path d="M20.5 14.2A8.5 8.5 0 0 1 9.8 3.5a8.5 8.5 0 1 0 10.7 10.7Z" />
      </svg>
    </span>
  </button>
</template>
