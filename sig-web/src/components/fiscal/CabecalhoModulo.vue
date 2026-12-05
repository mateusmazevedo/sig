<script setup lang="ts">
import BotaoVoltar from '@/components/ui/BotaoVoltar.vue'
import { formatarCompetencia } from '@/utils/format'

/** Cabecalho padrao dos modulos fiscais: voltar, rotulo, titulo, descricao e a competencia dos dados exibidos. */
defineProps<{ rotulo: string; titulo: string; descricao: string; competencia?: string }>()
</script>

<template>
  <BotaoVoltar />
  <div class="mt-6 flex flex-wrap items-start justify-between gap-3">
    <div class="min-w-0">
      <p class="rotulo-secao">{{ rotulo }}</p>
      <h1 class="mt-2 titulo-pagina">{{ titulo }}</h1>
      <p class="mt-2 max-w-3xl text-sm text-slate-600 dark:text-slate-400">{{ descricao }}</p>
    </div>
    <div class="flex flex-wrap items-center gap-2">
      <span v-if="competencia" class="badge badge-neutro">Competência {{ formatarCompetencia(competencia) }}</span>
      <slot name="acoes" />
    </div>
  </div>
</template>
