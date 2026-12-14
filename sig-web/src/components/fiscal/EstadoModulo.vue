<script setup lang="ts">
/** Estados de um modulo fiscal sem dados para mostrar: carregando, falha (com nova tentativa) e municipio sem carga. */
defineProps<{ carregando: boolean; erro: boolean; vazio: boolean }>()
defineEmits<{ tentar: [] }>()
</script>

<template>
  <section v-if="carregando" class="cartao mt-6" role="status" aria-live="polite">
    <p class="sr-only">Carregando dados fiscais…</p>
    <div class="mt-4 grid gap-3 sm:grid-cols-2 xl:grid-cols-4" aria-hidden="true">
      <div v-for="n in 4" :key="n" class="cartao h-24 animate-pulse !p-4"><div class="h-3 w-1/2 rounded-[2px] bg-slate-200 dark:bg-slate-700" /><div class="mt-4 h-7 w-3/4 rounded-[2px] bg-slate-200 dark:bg-slate-700" /></div>
    </div>
  </section>
  <section v-else-if="erro" class="cartao mt-6" role="alert">
    <h2 class="titulo-secao">Não foi possível carregar</h2>
    <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">Houve uma falha ao consultar os dados fiscais do município. Tente novamente.</p>
    <button type="button" class="botao-primario mt-4" @click="$emit('tentar')">Tentar novamente</button>
  </section>
  <section v-else-if="vazio" class="cartao mt-6">
    <h2 class="titulo-secao">Sem dados carregados</h2>
    <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">
      Este município ainda não tem dados fiscais carregados. Eles aparecem aqui assim que a integração com o sistema contábil enviar a competência.
    </p>
  </section>
</template>
