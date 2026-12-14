<script setup lang="ts">
/**
 * Casca das telas logadas: SIDEBAR ESQUERDA fixa e densa (estilo mesa de trabalho / ERP).
 * Topo: logo + municipio. Corpo: lista simples de modulos, com icone pequeno. Rodape: usuario, modo de cor e Sair.
 * Em telas estreitas a sidebar vira uma gaveta aberta por uma barra fina no topo.
 * Os links aparecem so para quem tem o papel (o backend continua sendo a barreira; isto so evita link morto).
 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { RouterLink, RouterView, useRoute } from 'vue-router'
import { useModoCor } from '@/composables/useModoCor'
import { useTheme } from '@/composables/useTheme'
import BuscaGlobal from '@/components/layout/BuscaGlobal.vue'
import PaletaComandos from '@/components/layout/PaletaComandos.vue'
import { useAuthStore } from '@/stores/authStore'
import { PAPEIS_ADMIN, PAPEIS_ALMOX_LER, PAPEIS_ARRECADACAO, PAPEIS_COMPROVANTES, PAPEIS_CONTRATOS, PAPEIS_DESPACHO, PAPEIS_FISCAL, PAPEIS_FOLHA_SERVIDOR, PAPEIS_GESTAO, PAPEIS_IMPORTACAO, PAPEIS_LICITACOES, PAPEIS_SIMULADOR } from '@/router/papeis'

const auth = useAuthStore()
const { tema } = useTheme()
const { escuro, alternar } = useModoCor()
const base = import.meta.env.BASE_URL
const route = useRoute()

/** Icones de 16 px (traco, sem preenchimento), um caminho SVG por modulo. */
const ICONES: Record<string, string> = {
  painel: 'M3 3h7v7H3zM14 3h7v4h-7zM14 11h7v10h-7zM3 14h7v7H3z',
  despachos: 'M4 4h16v12H5.5L4 18zM8 9h8M8 12h5',
  processos: 'M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z',
  licitacoes: 'M5 3h10l4 4v14H5zM14 3v5h5M8 12h8M8 16h8',
  arrecadacao: 'M3 20h18M6 20V11M11 20V6M16 20v-7M21 20V9',
  execucao: 'M4 4v16h16M8 16l3-4 3 2 5-7',
  folha: 'M4 5h16v14H4zM4 10h16M9 10v9',
  contratos: 'M6 3h9l4 4v14H6zM9 12h7M9 16h7M9 8h3',
  comprovantes: 'M5 3h14v18l-3-2-2 2-2-2-2 2-2-2-3 2zM9 8h6M9 12h6',
  simulador: 'M5 4h14v16H5zM8 8h8M8 12h2M12 12h2M16 12h0M8 16h2M12 16h2M16 16h0',
  almoxarifado: 'M3 7l9-4 9 4v10l-9 4-9-4zM3 7l9 4 9-4M12 11v10',
  patrimonio: 'M4 6h16v4H4zM6 10v10M18 10v10M9 14h6',
  importacao: 'M12 3v12M7 10l5 5 5-5M4 20h16',
  acessos: 'M9 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7zM2.5 20c.6-3.6 3.2-5.5 6.5-5.5s5.9 1.9 6.5 5.5M17 11l1.8 1.8L22 9.5',
}

/**
 * Itens agrupados por AREA DE TRABALHO (nao por modulo tecnico). Cada grupo so aparece se tiver ao menos um item
 * visivel para o papel. A ordem dos grupos e dos itens e a ordem de exibicao.
 */
const AREAS = ['Início', 'Despachos', 'Compras e contratos', 'Fiscal', 'Ferramentas', 'Administração'] as const

const todosOsLinks = computed(() => [
  { area: 'Início', nome: 'Painel', to: { name: 'painel' }, ic: 'painel', visivel: auth.temAlgumPapel(...PAPEIS_GESTAO) },
  { area: 'Despachos', nome: 'Caixa de Despachos', to: { name: 'despachos' }, ic: 'despachos', visivel: auth.temAlgumPapel(...PAPEIS_DESPACHO) },
  { area: 'Despachos', nome: 'Processos', to: { name: 'processos' }, ic: 'processos', visivel: auth.temAlgumPapel(...PAPEIS_DESPACHO) },
  { area: 'Compras e contratos', nome: 'Licitações', to: { name: 'licitacoes' }, ic: 'licitacoes', visivel: auth.temAlgumPapel(...PAPEIS_LICITACOES) },
  { area: 'Compras e contratos', nome: 'Contratos', to: { name: 'contratos' }, ic: 'contratos', visivel: auth.temAlgumPapel(...PAPEIS_CONTRATOS) },
  { area: 'Compras e contratos', nome: 'Almoxarifado', to: { name: 'almoxarifado' }, ic: 'almoxarifado', visivel: auth.temAlgumPapel(...PAPEIS_ALMOX_LER) },
  { area: 'Compras e contratos', nome: 'Patrimônio', to: { name: 'patrimonio' }, ic: 'patrimonio', visivel: auth.temAlgumPapel(...PAPEIS_ALMOX_LER) },
  { area: 'Compras e contratos', nome: 'Comprovantes', to: { name: 'comprovantes' }, ic: 'comprovantes', visivel: auth.temAlgumPapel(...PAPEIS_COMPROVANTES) },
  { area: 'Fiscal', nome: 'Finanças', to: { name: auth.temAlgumPapel(...PAPEIS_ARRECADACAO) ? 'arrecadacao' : 'execucao' }, ic: 'arrecadacao', visivel: auth.temAlgumPapel(...PAPEIS_FISCAL, ...PAPEIS_ARRECADACAO, ...PAPEIS_FOLHA_SERVIDOR) },
  { area: 'Ferramentas', nome: 'Simulador', to: { name: 'simulador' }, ic: 'simulador', visivel: auth.temAlgumPapel(...PAPEIS_SIMULADOR) },
  { area: 'Ferramentas', nome: 'Carga de Dados', to: { name: 'importacao' }, ic: 'importacao', visivel: auth.temAlgumPapel(...PAPEIS_IMPORTACAO) },
  { area: 'Administração', nome: 'Acessos', to: { name: 'acessos' }, ic: 'acessos', visivel: auth.temAlgumPapel(...PAPEIS_ADMIN) },
])

const links = computed(() => todosOsLinks.value.filter((link) => link.visivel))

/** Grupos com pelo menos um item visivel, na ordem de AREAS. */
const grupos = computed(() =>
  AREAS.map((area) => ({ area, itens: links.value.filter((l) => l.area === area) })).filter((g) => g.itens.length > 0),
)

/** Pagina inicial: o painel para quem o tem; para os demais perfis, a primeira tela a que tem acesso. */
const inicio = computed(() => links.value[0]?.to ?? { name: 'painel' })

/** Um modulo fica ativo tambem nas telas filhas (ex.: /processos/:id acende "Processos"). */
const ativo = (nome: string) => {
  const n = String(route.name ?? '')
  if (nome === 'processos' && n === 'processo') return true
  if (nome === 'contratos' && n === 'contrato') return true
  // Finanças: uma entrada cobre as telas fiscais (abas)
  if ((nome === 'arrecadacao' || nome === 'execucao') && ['arrecadacao', 'execucao', 'folha', 'folha-servidores'].includes(n)) return true
  return n === nome
}

// gaveta (so em telas estreitas): fecha ao navegar, com Esc ou ao tocar fora
const aberto = ref(false)
watch(() => route.fullPath, () => (aberto.value = false))
const aoTeclar = (e: KeyboardEvent) => e.key === 'Escape' && (aberto.value = false)
watch(aberto, (v) => {
  if (v) window.addEventListener('keydown', aoTeclar)
  else window.removeEventListener('keydown', aoTeclar)
})
// status do sistema: reflete a conexao REAL do navegador (nao afirma nada que nao se mede)
const conectado = ref(typeof navigator === 'undefined' ? true : navigator.onLine)
const marcarOnline = () => (conectado.value = true)
const marcarOffline = () => (conectado.value = false)
onMounted(() => {
  window.addEventListener('online', marcarOnline)
  window.addEventListener('offline', marcarOffline)
})
onBeforeUnmount(() => {
  window.removeEventListener('keydown', aoTeclar)
  window.removeEventListener('online', marcarOnline)
  window.removeEventListener('offline', marcarOffline)
})
</script>

<template>
  <div class="relative flex min-h-dvh flex-col md:flex-row">
    <!-- barra fina so no celular: abre a gaveta -->
    <header class="sticky top-0 z-30 flex h-12 shrink-0 items-center gap-3 border-b border-slate-200/80 dark:border-slate-800/80 bg-white px-3 pt-[env(safe-area-inset-top)] text-slate-900 dark:text-slate-100 md:hidden">
      <button type="button" class="flex h-10 w-10 items-center justify-center hover:bg-slate-100 dark:hover:bg-slate-800" aria-label="Abrir menu" aria-controls="menu-principal" :aria-expanded="aberto" @click="aberto = true">
        <svg viewBox="0 0 24 24" class="h-5 w-5" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M4 6h16M4 12h16M4 18h16" /></svg>
      </button>
      <RouterLink :to="inicio" class="flex items-center gap-2" aria-label="SIG: ir para a página inicial">
        <img :src="`${base}logo.svg`" alt="" class="h-6 w-6 object-contain" width="24" height="24" />
        <span class="text-sm font-extrabold tracking-[0.08em]">SIG</span>
      </RouterLink>
      <span v-if="tema?.nome" class="truncate text-sm text-slate-600 dark:text-slate-300">{{ tema.nome }}</span>
    </header>

    <div v-if="aberto" class="fixed inset-0 z-40 bg-slate-950/60 md:hidden" aria-hidden="true" @click="aberto = false" />

    <!-- SIDEBAR -->
    <aside
      id="menu-principal"
      class="fixed inset-y-0 left-0 z-50 flex w-60 -translate-x-full flex-col border-r border-white/60 bg-white/60 text-slate-600 shadow-[0_0_40px_-12px_rgb(15_23_42_/_0.25)] backdrop-blur-xl dark:border-white/10 dark:bg-slate-900/50 dark:text-slate-300 dark:shadow-[0_0_40px_-12px_rgb(0_0_0_/_0.7)] transition-transform duration-150 md:sticky md:top-0 md:z-20 md:h-dvh md:w-56 md:shrink-0 md:translate-x-0"
      :class="{ 'translate-x-0': aberto }"
      aria-label="Navegação principal"
    >
      <RouterLink :to="inicio" class="flex h-16 items-center gap-3 border-b border-slate-200/80 dark:border-slate-800/80 px-4 pt-[env(safe-area-inset-top)]" aria-label="SIG: ir para a página inicial">
        <img :src="`${base}logo.svg`" alt="" class="h-8 w-8 shrink-0 object-contain" width="32" height="32" />
        <span class="min-w-0">
          <span class="block text-base font-extrabold leading-none tracking-[0.08em] text-slate-900 dark:text-white">SIG</span>
          <span v-if="tema?.nome" class="mt-1 block truncate text-xs text-slate-500 dark:text-slate-400">{{ tema.nome }}</span>
        </span>
      </RouterLink>

      <nav class="menu-rolagem flex-1 overflow-y-auto py-1">
        <div v-for="g in grupos" :key="g.area" class="mb-2">
          <p class="px-4 pb-0.5 pt-2 text-[10px] font-semibold uppercase tracking-[0.12em] text-slate-500">{{ g.area }}</p>
          <ul>
            <li v-for="l in g.itens" :key="l.nome">
              <RouterLink
                :to="l.to"
                class="flex h-8 items-center gap-3 border-l-2 border-transparent px-4 text-sm transition-all duration-150 text-slate-600 dark:text-slate-300 hover:bg-slate-100 hover:text-slate-900 dark:hover:bg-slate-800 dark:hover:text-white"
                :class="ativo(String(l.to.name)) ? '!border-slate-900 bg-slate-100 font-semibold !text-slate-900 dark:!border-slate-100 dark:bg-slate-800 dark:!text-white' : ''"
                :aria-current="ativo(String(l.to.name)) ? 'page' : undefined"
              >
                <svg viewBox="0 0 24 24" class="h-4 w-4 shrink-0" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                  <path :d="ICONES[l.ic]" />
                </svg>
                <span class="truncate">{{ l.nome }}</span>
              </RouterLink>
            </li>
          </ul>
        </div>
      </nav>

      <div class="border-t border-slate-200/80 dark:border-slate-800/80 p-3">
        <p class="flex items-center gap-2 px-1 text-[11px] font-semibold uppercase tracking-wider" :class="conectado ? 'text-emerald-400' : 'text-amber-400'" role="status" aria-live="polite">
          <span class="relative flex h-2 w-2" aria-hidden="true">
            <span v-if="conectado" class="absolute inline-flex h-full w-full animate-ping rounded-full bg-emerald-400 opacity-60" />
            <span class="relative inline-flex h-2 w-2 rounded-full" :class="conectado ? 'bg-emerald-500' : 'bg-amber-500'" />
          </span>
          {{ conectado ? 'Sistema online' : 'Sem conexão' }}
        </p>
        <p v-if="auth.autenticado" class="mt-2 truncate px-1 text-xs text-slate-500 dark:text-slate-400">{{ auth.nome }}</p>
        <div class="mt-2 flex items-center gap-1">
          <button type="button" role="switch" :aria-checked="escuro" aria-label="Modo escuro" class="flex h-8 flex-1 items-center justify-center gap-2 text-xs text-slate-600 dark:text-slate-300 hover:bg-slate-100 hover:text-slate-900 dark:hover:bg-slate-800 dark:hover:text-white" @click="alternar()">
            <svg viewBox="0 0 24 24" class="h-4 w-4" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <path v-if="escuro" d="M20 14.5A8 8 0 0 1 9.5 4 8 8 0 1 0 20 14.5z" />
              <g v-else><circle cx="12" cy="12" r="4" /><path d="M12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5 5l1.4 1.4M17.6 17.6 19 19M5 19l1.4-1.4M17.6 6.4 19 5" /></g>
            </svg>
            {{ escuro ? 'Escuro' : 'Claro' }}
          </button>
          <button v-if="auth.autenticado" type="button" class="flex h-8 flex-1 items-center justify-center text-xs text-slate-600 dark:text-slate-300 hover:bg-slate-100 hover:text-slate-900 dark:hover:bg-slate-800 dark:hover:text-white" @click="auth.sair()">Sair</button>
        </div>
      </div>
    </aside>

    <PaletaComandos :comandos="links.map((l) => ({ nome: l.nome, area: l.area, to: l.to }))" />

    <div class="flex min-w-0 flex-1 flex-col">
      <div v-if="auth.autenticado" class="sticky top-0 z-20 flex h-16 items-center gap-4 border-b border-white/60 bg-white/60 px-4 backdrop-blur-xl sm:px-6 dark:border-white/10 dark:bg-slate-900/50">
        <BuscaGlobal class="flex-1" />
      </div>
      <RouterView />
    </div>
  </div>
</template>
