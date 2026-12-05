<script setup lang="ts">
import { watch } from 'vue'
import AppToasts from '@/components/AppToasts.vue'
import { useModoCor } from '@/composables/useModoCor'
import { useTheme } from '@/composables/useTheme'
import { useAuthStore } from '@/stores/authStore'

const auth = useAuthStore()
const { carregar, limpar } = useTheme()
useModoCor() // mantem o <html> no modo certo em TODAS as rotas, tenha a tela um botao ou nao

// Logou (ou trocou de municipio): carrega o tema dele. Saiu: volta ao tema padrao.
watch(
  () => auth.tenantId,
  (tenantId) => (tenantId ? void carregar(tenantId) : limpar()),
  { immediate: true },
)
</script>

<template>
  <RouterView />
  <AppToasts />
</template>
