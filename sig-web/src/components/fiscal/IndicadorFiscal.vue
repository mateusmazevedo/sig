<script setup lang="ts">
/** Um indicador de alto nivel: rotulo, valor em destaque, apoio e um selo de situacao opcional. */
defineProps<{
  rotulo: string
  valor: string
  apoio?: string
  selo?: string
  tom?: 'neutro' | 'sucesso' | 'alerta' | 'critico'
}>()
</script>

<template>
  <div class="cartao !p-5">
    <p class="text-xs font-semibold uppercase tracking-wide text-slate-600 dark:text-slate-300">{{ rotulo }}</p>
    <p class="mt-2 text-2xl font-semibold tabular-nums text-slate-900 dark:text-slate-50">{{ valor }}</p>
    <div class="mt-2 flex flex-wrap items-center gap-2">
      <span v-if="selo" class="badge" :class="`badge-${tom ?? 'neutro'}`">{{ selo }}</span>
      <span v-if="apoio" class="text-sm text-slate-600 dark:text-slate-400">{{ apoio }}</span>
    </div>
  </div>
</template>
