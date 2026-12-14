<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { useAuthStore } from '@/stores/authStore'
import { PAPEIS_ARRECADACAO, PAPEIS_FISCAL, PAPEIS_FOLHA_SERVIDOR } from '@/router/papeis'

/**
 * Abas do modulo Finanças (Arrecadação, Execução, Folha, Folha por servidor). Uma so entrada no menu; cada aba
 * aparece so para quem tem acesso a ela. As rotas continuam as mesmas (links e marcadores antigos funcionam).
 */
const auth = useAuthStore()
const route = useRoute()

const abas = computed(() =>
  [
    { nome: 'Arrecadação & Caixa', to: { name: 'arrecadacao' }, visivel: auth.temAlgumPapel(...PAPEIS_ARRECADACAO) },
    { nome: 'Execução orçamentária', to: { name: 'execucao' }, visivel: auth.temAlgumPapel(...PAPEIS_FISCAL) },
    { nome: 'Folha de pagamento', to: { name: 'folha' }, visivel: auth.temAlgumPapel(...PAPEIS_FISCAL) },
    { nome: 'Folha por servidor', to: { name: 'folha-servidores' }, visivel: auth.temAlgumPapel(...PAPEIS_FOLHA_SERVIDOR) },
  ].filter((a) => a.visivel),
)
</script>

<template>
  <nav aria-label="Finanças" class="mb-6 flex flex-wrap gap-1 border-b border-slate-200 dark:border-slate-800">
    <RouterLink
      v-for="a in abas"
      :key="a.nome"
      :to="a.to"
      class="-mb-px border-b-2 px-4 py-2.5 text-sm font-medium text-slate-500 hover:text-slate-900 dark:hover:text-slate-100"
      :class="route.name === a.to.name ? 'border-slate-900 text-slate-900 dark:border-slate-100 dark:text-slate-100' : 'border-transparent'"
      :aria-current="route.name === a.to.name ? 'page' : undefined"
    >
      {{ a.nome }}
    </RouterLink>
  </nav>
</template>
