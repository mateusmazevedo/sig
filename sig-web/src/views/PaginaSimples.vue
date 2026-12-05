<script setup lang="ts">
import { useRoute } from 'vue-router'

const route = useRoute()
</script>

<template>
  <main class="mx-auto flex min-h-dvh max-w-sm flex-col items-center justify-center px-6 text-center">
    <h1 class="titulo-secao">{{ route.meta.titulo }}</h1>
    <p class="mt-2 text-slate-600 dark:text-slate-400">{{ route.meta.mensagem }}</p>
    <RouterLink :to="{ name: 'painel' }" class="mt-6 flex min-h-11 items-center font-semibold text-primary underline">
      Voltar ao painel
    </RouterLink>
  </main>
</template>
