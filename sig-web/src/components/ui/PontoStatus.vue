<script setup lang="ts">
/**
 * Bolinha de status. `travado` pulsa em vermelho para chamar a atencao; `andamento` e solida; `concluido` e
 * contorno. O texto vai junto (nunca so a cor), para leitura em tons de cinza.
 */
withDefaults(defineProps<{ tom: 'travado' | 'andamento' | 'concluido' | 'neutro'; texto: string }>(), {})
</script>

<template>
  <span class="inline-flex items-center gap-1.5 whitespace-nowrap text-xs font-semibold uppercase tracking-wider"
        :class="tom === 'travado' ? 'text-red-800 dark:text-red-300' : tom === 'andamento' ? 'text-slate-800 dark:text-slate-200' : 'text-slate-600 dark:text-slate-400'">
    <span class="relative inline-flex h-2 w-2 shrink-0" aria-hidden="true">
      <span v-if="tom === 'travado'" class="absolute inline-flex h-full w-full animate-pulse rounded-full bg-red-600 opacity-75 dark:bg-red-400" />
      <span class="relative inline-flex h-2 w-2 rounded-full"
            :class="tom === 'travado' ? 'bg-red-700 dark:bg-red-500' : tom === 'andamento' ? 'bg-slate-800 dark:bg-slate-200' : tom === 'concluido' ? 'border border-slate-500 bg-transparent' : 'bg-slate-400'" />
    </span>
    {{ texto }}
  </span>
</template>
