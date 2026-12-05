<script setup lang="ts">
import { RouterLink, type RouteLocationRaw } from 'vue-router'

/** Botao "Voltar" unico do app: mesmo visual em todas as telas (o respiro do topo vem do <main> da tela). */
withDefaults(defineProps<{ para?: RouteLocationRaw; rotulo?: string }>(), {
  para: () => ({ name: 'painel' }),
  rotulo: 'Voltar ao painel',
})
</script>

<template>
  <RouterLink :to="para" class="botao-vidro"><span aria-hidden="true">←</span> {{ rotulo }}</RouterLink>
</template>
