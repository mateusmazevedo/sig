<script setup lang="ts">
import { useId } from 'vue'

/**
 * Marca do SIG: um escudo (blindagem) com a linha de indicadores subindo (inteligencia gerencial).
 * O texto usa currentColor: quem usa define a cor.
 */
withDefaults(
  defineProps<{
    /** Lado do simbolo, em px. */
    tamanho?: number
    /** Mostra o nome "SIG" ao lado do simbolo. */
    nome?: boolean
    /** Mostra "Sistema de Inteligência Gerencial" sob o nome. */
    legenda?: boolean
  }>(),
  { tamanho: 40, nome: true, legenda: false },
)

const id = useId()
</script>

<template>
  <span class="inline-flex items-center gap-3">
    <svg :width="tamanho" :height="tamanho" viewBox="0 0 40 40" fill="none" role="img" aria-label="SIG" class="shrink-0">
      <defs>
        <linearGradient :id="`${id}-g`" x1="4" y1="2" x2="36" y2="38" gradientUnits="userSpaceOnUse">
          <stop stop-color="#34d399" />
          <stop offset="1" stop-color="#0ea5e9" />
        </linearGradient>
      </defs>
      <rect width="40" height="40" rx="11" :fill="`url(#${id}-g)`" />
      <!-- reflexo no topo: o mesmo vidro das superficies -->
      <rect x="0.5" y="0.5" width="39" height="39" rx="10.5" stroke="white" stroke-opacity="0.35" />
      <path d="M20 8.5 29.5 12.2V20c0 5.4-4.1 9.4-9.5 11.2C14.6 29.4 10.5 25.4 10.5 20v-7.8L20 8.5Z" stroke="#020617" stroke-width="2.2" stroke-linejoin="round" />
      <path d="m14.6 22.2 3.7-3.6 3 2.7 4.6-5.1" stroke="#020617" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" />
    </svg>
    <span v-if="nome" class="flex flex-col leading-none">
      <span class="text-xl font-bold tracking-tight">SIG</span>
      <span v-if="legenda" class="mt-1.5 text-[0.65rem] font-medium uppercase tracking-[0.1em] opacity-70">Sistema de Inteligência Gerencial</span>
    </span>
  </span>
</template>
