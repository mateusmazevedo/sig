<script setup lang="ts">
/** Estado vazio amigavel com ilustracao em SVG (cores do municipio via text-primary). */
defineProps<{
  variante: 'vazio' | 'sem-resultados' | 'erro'
  titulo: string
  descricao: string
}>()
</script>

<template>
  <div class="flex flex-col items-center px-6 py-14 text-center sm:py-20">
    <svg class="h-40 w-40 text-primary" viewBox="0 0 160 160" fill="none" aria-hidden="true">
      <circle cx="80" cy="80" r="70" fill="currentColor" opacity="0.06" />
      <circle cx="80" cy="80" r="52" fill="currentColor" opacity="0.08" />

      <!-- ninguem cadastrado -->
      <template v-if="variante === 'vazio'">
        <circle cx="80" cy="66" r="17" class="fill-white dark:fill-slate-900" stroke="currentColor" stroke-width="3" />
        <path d="M48 118c3-19 16-29 32-29s29 10 32 29" class="fill-white dark:fill-slate-900" stroke="currentColor" stroke-width="3" stroke-linecap="round" />
        <circle cx="121" cy="43" r="14" fill="currentColor" />
        <path d="M121 36v14M114 43h14" class="stroke-primary-contrast" stroke-width="3.5" stroke-linecap="round" />
        <circle cx="35" cy="52" r="4" fill="currentColor" opacity="0.35" />
        <circle cx="126" cy="112" r="5" fill="currentColor" opacity="0.25" />
      </template>

      <!-- busca sem resultado -->
      <template v-else-if="variante === 'sem-resultados'">
        <circle cx="72" cy="72" r="28" class="fill-white dark:fill-slate-900" stroke="currentColor" stroke-width="4" />
        <path d="m93 93 26 26" stroke="currentColor" stroke-width="7" stroke-linecap="round" />
        <path d="M62 72h20" stroke="currentColor" stroke-width="4" stroke-linecap="round" opacity="0.5" />
        <circle cx="122" cy="46" r="4" fill="currentColor" opacity="0.35" />
        <circle cx="34" cy="116" r="5" fill="currentColor" opacity="0.25" />
      </template>

      <!-- falha de carregamento -->
      <template v-else>
        <path
          d="M52 104a22 22 0 0 1 4-43 30 30 0 0 1 58 6 19 19 0 0 1-2 37Z"
          class="fill-white dark:fill-slate-900"
          stroke="currentColor"
          stroke-width="3.5"
          stroke-linejoin="round"
        />
        <path d="M80 70v18" stroke="currentColor" stroke-width="5" stroke-linecap="round" />
        <circle cx="80" cy="98" r="3.5" fill="currentColor" />
      </template>
    </svg>

    <h3 class="mt-2 text-lg font-semibold tracking-tight text-slate-900 dark:text-slate-100">{{ titulo }}</h3>
    <p class="mt-1.5 max-w-sm text-sm leading-relaxed text-slate-600 dark:text-slate-400">{{ descricao }}</p>
    <div v-if="$slots.acao" class="mt-6"><slot name="acao" /></div>
  </div>
</template>
