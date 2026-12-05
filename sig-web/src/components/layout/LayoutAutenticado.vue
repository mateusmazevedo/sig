<script setup lang="ts">
/**
 * Casca das telas logadas: uma barra superior solida com a navegacao principal em linha propria.
 * Os links aparecem so para quem tem o papel (o backend continua sendo a barreira; isto so evita link morto).
 * As telas entram no <RouterView> abaixo da barra; nenhuma delas repete navegacao no proprio cabecalho.
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { RouterLink, RouterView, useRoute } from 'vue-router'
import BotaoModoCor from '@/components/ui/BotaoModoCor.vue'
import { useTheme } from '@/composables/useTheme'
import { useAuthStore } from '@/stores/authStore'
import { PAPEIS_ADMIN, PAPEIS_ARRECADACAO, PAPEIS_COMPROVANTES, PAPEIS_CONTRATOS, PAPEIS_DESPACHO, PAPEIS_FISCAL, PAPEIS_GESTAO, PAPEIS_IMPORTACAO, PAPEIS_LICITACOES, PAPEIS_SIMULADOR } from '@/router/papeis'

const auth = useAuthStore()
const { tema } = useTheme()
const base = import.meta.env.BASE_URL

/** Pagina inicial: o painel para quem o tem; para os demais perfis, a primeira tela a que tem acesso. */
const inicio = computed(() => links.value[0]?.to ?? { name: 'painel' })

// menu sanduiche: abre uma gaveta lateral; fecha ao navegar, com Esc ou ao tocar fora
const aberto = ref(false)
const route = useRoute()
watch(() => route.fullPath, () => (aberto.value = false))
const aoTeclar = (e: KeyboardEvent) => e.key === 'Escape' && (aberto.value = false)
watch(aberto, (v) => {
  if (v) window.addEventListener('keydown', aoTeclar)
  else window.removeEventListener('keydown', aoTeclar)
  document.body.style.overflow = v ? 'hidden' : ''
})
onBeforeUnmount(() => {
  window.removeEventListener('keydown', aoTeclar)
  document.body.style.overflow = ''
})

const links = computed(() =>
  [
    { nome: 'Painel', to: { name: 'painel' }, visivel: auth.temAlgumPapel(...PAPEIS_GESTAO) },
    { nome: 'Despachos', to: { name: 'despachos' }, visivel: auth.temAlgumPapel(...PAPEIS_DESPACHO) },
    { nome: 'Processos', to: { name: 'processos' }, visivel: auth.temAlgumPapel(...PAPEIS_DESPACHO) },
    { nome: 'Arrecadação & Caixa', to: { name: 'arrecadacao' }, visivel: auth.temAlgumPapel(...PAPEIS_ARRECADACAO) },
    { nome: 'Execução Orçamentária', to: { name: 'execucao' }, visivel: auth.temAlgumPapel(...PAPEIS_FISCAL) },
    { nome: 'Folha de Pagamento', to: { name: 'folha' }, visivel: auth.temAlgumPapel(...PAPEIS_FISCAL) },
    { nome: 'Contratos', to: { name: 'contratos' }, visivel: auth.temAlgumPapel(...PAPEIS_CONTRATOS) },
    { nome: 'Comprovantes', to: { name: 'comprovantes' }, visivel: auth.temAlgumPapel(...PAPEIS_COMPROVANTES) },
    { nome: 'Licitações', to: { name: 'licitacoes' }, visivel: auth.temAlgumPapel(...PAPEIS_LICITACOES) },
    { nome: 'Simulador', to: { name: 'simulador' }, visivel: auth.temAlgumPapel(...PAPEIS_SIMULADOR) },
    { nome: 'Carga de Dados', to: { name: 'importacao' }, visivel: auth.temAlgumPapel(...PAPEIS_IMPORTACAO) },
    { nome: 'Acessos', to: { name: 'acessos' }, visivel: auth.temAlgumPapel(...PAPEIS_ADMIN) },
  ].filter((link) => link.visivel),
)
</script>

<template>
  <div class="relative flex min-h-dvh flex-col">
    <header class="vidro sticky top-0 z-40 border-x-0 border-t-0 pt-[env(safe-area-inset-top)]">
      <div class="mx-auto flex max-w-7xl items-center gap-x-4 px-4 py-4 sm:px-6 lg:px-8 sm:px-6 lg:px-8">
        <div class="flex min-w-0 flex-1 items-center gap-4" aria-label="SIG">
          <button
            type="button"
            class="-ml-2 flex h-14 w-14 shrink-0 items-center justify-center rounded-xl text-slate-700 transition hover:bg-slate-900/5 dark:text-slate-200 dark:hover:bg-white/10"
            aria-label="Abrir menu"
            aria-controls="menu-principal"
            :aria-expanded="aberto"
            @click="aberto = true"
          >
            <svg viewBox="0 0 24 24" class="h-8 w-8" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true">
              <path d="M4 6h16M4 12h16M4 18h16" />
            </svg>
          </button>
          <RouterLink :to="inicio" class="flex shrink-0 items-center gap-4 rounded-lg" aria-label="SIG: ir para a página inicial">
            <img :src="`${base}logo.svg`" alt="" class="h-10 w-10 shrink-0 object-contain" width="40" height="40" />
            <span class="text-2xl font-extrabold leading-none tracking-[0.08em] text-slate-900 dark:text-white">SIG</span>
          </RouterLink>
          <span v-if="tema?.nome" class="h-8 w-px shrink-0 bg-slate-300 dark:bg-slate-600" aria-hidden="true" />
          <span v-if="tema?.nome" class="truncate text-lg font-medium text-slate-700 dark:text-slate-300">{{ tema.nome }}</span>
        </div>

        <div class="flex shrink-0 items-center gap-1">
          <BotaoModoCor />
          <button
            v-if="auth.autenticado"
            type="button"
            class="flex min-h-12 items-center rounded-xl px-4 text-base font-medium text-slate-500 transition hover:bg-slate-900/5 hover:text-slate-800 dark:text-slate-400 dark:hover:bg-white/10 dark:hover:text-slate-200"
            @click="auth.sair()"
          >
            Sair
          </button>
        </div>

      </div>
    </header>

    <Teleport to="body">
      <Transition name="menu">
        <div v-if="aberto" class="fixed inset-0 z-50 flex">
          <div class="absolute inset-0 bg-slate-950/60" aria-hidden="true" @click="aberto = false" />
          <nav
            id="menu-principal"
            aria-label="Navegação principal"
            class="menu-gaveta relative flex h-full w-72 max-w-[85vw] flex-col gap-1 overflow-y-auto bg-white p-3 pt-[calc(env(safe-area-inset-top)+0.75rem)] shadow-2xl dark:bg-slate-900"
          >
            <div class="mb-2 flex items-center justify-between px-2">
              <span class="text-base font-extrabold tracking-[0.08em] text-slate-900 dark:text-white">SIG</span>
              <button
                type="button"
                class="flex h-11 w-11 items-center justify-center rounded-xl text-slate-600 hover:bg-slate-900/5 dark:text-slate-300 dark:hover:bg-white/10"
                aria-label="Fechar menu"
                @click="aberto = false"
              >
                <svg viewBox="0 0 24 24" class="h-6 w-6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true">
                  <path d="M6 6l12 12M18 6L6 18" />
                </svg>
              </button>
            </div>
            <RouterLink
              v-for="link in links"
              :key="link.nome"
              :to="link.to"
              class="flex min-h-11 items-center rounded-xl px-3 text-sm font-medium text-slate-700 transition hover:bg-slate-100 dark:text-slate-300 dark:hover:bg-white/10"
              exact-active-class="!bg-slate-900/10 !text-slate-900 font-semibold dark:!bg-white/15 dark:!text-white"
            >
              {{ link.nome }}
            </RouterLink>
          </nav>
        </div>
      </Transition>
    </Teleport>

    <div class="flex flex-1 flex-col">
      <RouterView />
    </div>
  </div>
</template>

<style scoped>
.menu-enter-active,
.menu-leave-active {
  transition: opacity 0.18s ease;
}
.menu-enter-active .menu-gaveta,
.menu-leave-active .menu-gaveta {
  transition: transform 0.18s ease;
}
.menu-enter-from,
.menu-leave-to {
  opacity: 0;
}
.menu-enter-from .menu-gaveta,
.menu-leave-to .menu-gaveta {
  transform: translateX(-100%);
}
@media (prefers-reduced-motion: reduce) {
  .menu-enter-active,
  .menu-leave-active,
  .menu-enter-active .menu-gaveta,
  .menu-leave-active .menu-gaveta {
    transition: none;
  }
}
</style>
