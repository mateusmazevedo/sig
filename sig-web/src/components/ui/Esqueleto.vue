<script setup lang="ts">
/** Bloco de carregamento: pulso sutil no lugar de texto seco "Carregando...". Respeita prefers-reduced-motion. */
withDefaults(defineProps<{ altura?: string; largura?: string; rotulo?: string }>(), {
  altura: 'h-4',
  largura: 'w-full',
  rotulo: 'Carregando',
})
</script>

<template>
  <div role="status" :aria-label="rotulo" class="animate-pulse rounded-[2px] bg-slate-200 motion-reduce:animate-none dark:bg-slate-800" :class="[altura, largura]" />
</template>
