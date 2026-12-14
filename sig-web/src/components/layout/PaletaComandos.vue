<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter, type RouteLocationRaw } from 'vue-router'
import { buscarGlobal, ROTULO_TIPO_BUSCA, type ResultadoBusca } from '@/services/buscaService'

/**
 * Paleta de comandos (Ctrl+K / Cmd+K): vai para qualquer tela que o papel ve e para processos, contratos e
 * licitacoes. Setas movem, Enter abre, Esc fecha. Os comandos de navegacao vem do menu (ja filtrados por papel).
 */
export interface Comando {
  nome: string
  area: string
  to: RouteLocationRaw
}

const props = defineProps<{ comandos: Comando[] }>()
const router = useRouter()
const aberta = ref(false)
const termo = ref('')
const indice = ref(0)
const resultados = ref<ResultadoBusca[]>([])
const campo = ref<HTMLInputElement | null>(null)
let timer: ReturnType<typeof setTimeout> | undefined
let seq = 0

const norm = (t: string) => t.normalize('NFD').replace(/\p{M}+/gu, '').toLowerCase()

const navegacao = computed(() => {
  const q = norm(termo.value.trim())
  return props.comandos.filter((c) => !q || norm(`${c.nome} ${c.area}`).includes(q))
})

type Item = { chave: string; rotulo: string; detalhe: string; rota: RouteLocationRaw; tag: string }
const itens = computed<Item[]>(() => [
  ...navegacao.value.map((c) => ({ chave: `nav:${c.nome}`, rotulo: c.nome, detalhe: c.area, rota: c.to, tag: 'Tela' })),
  ...resultados.value.map((r) => ({ chave: `busca:${r.rota}:${r.titulo}`, rotulo: r.titulo, detalhe: r.subtitulo, rota: r.rota, tag: ROTULO_TIPO_BUSCA[r.tipo] })),
])

watch(termo, (v) => {
  indice.value = 0
  clearTimeout(timer)
  const q = v.trim()
  if (q.length < 2) {
    resultados.value = []
    return
  }
  timer = setTimeout(async () => {
    const minha = ++seq
    try {
      const r = await buscarGlobal(q)
      if (minha === seq) resultados.value = r
    } catch {
      if (minha === seq) resultados.value = []
    }
  }, 220)
})

function abrir() {
  aberta.value = true
  termo.value = ''
  resultados.value = []
  indice.value = 0
  nextTick(() => campo.value?.focus())
}
function fechar() {
  aberta.value = false
}
function ir(item: Item | undefined) {
  if (!item) return
  fechar()
  void router.push(item.rota)
}

function aoTeclar(e: KeyboardEvent) {
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
    e.preventDefault()
    aberta.value ? fechar() : abrir()
    return
  }
  if (!aberta.value) return
  if (e.key === 'Escape') fechar()
  if (e.key === 'ArrowDown') {
    e.preventDefault()
    indice.value = Math.min(indice.value + 1, Math.max(itens.value.length - 1, 0))
  }
  if (e.key === 'ArrowUp') {
    e.preventDefault()
    indice.value = Math.max(indice.value - 1, 0)
  }
  if (e.key === 'Enter') {
    e.preventDefault()
    ir(itens.value[indice.value])
  }
}

onMounted(() => window.addEventListener('keydown', aoTeclar))
onBeforeUnmount(() => {
  window.removeEventListener('keydown', aoTeclar)
  clearTimeout(timer)
})
</script>

<template>
  <div v-if="aberta" class="fixed inset-0 z-[60] flex items-start justify-center bg-slate-950/50 px-4 pt-[12vh] backdrop-blur-sm" @mousedown.self="fechar">
    <div role="dialog" aria-modal="true" aria-label="Paleta de comandos" class="vidro-modal w-full max-w-xl overflow-hidden shadow-2xl">
      <div class="flex items-center gap-3 border-b border-slate-200 px-4 dark:border-slate-800">
        <svg viewBox="0 0 20 20" class="h-4 w-4 shrink-0 text-slate-500" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true"><circle cx="9" cy="9" r="5.5" /><path d="M13.5 13.5L17 17" /></svg>
        <input
          ref="campo"
          v-model="termo"
          type="text"
          autocomplete="off"
          class="h-14 w-full bg-transparent text-base outline-none placeholder:text-slate-500"
          placeholder="Ir para uma tela, processo, contrato…"
          aria-label="Digite para ir a uma tela ou buscar"
          role="combobox"
          aria-expanded="true"
          aria-controls="paleta-lista"
        />
        <kbd class="hidden shrink-0 rounded border border-slate-300 px-1.5 py-0.5 text-[11px] text-slate-500 sm:inline dark:border-slate-700">Esc</kbd>
      </div>
      <ul id="paleta-lista" role="listbox" class="max-h-[50vh] overflow-y-auto p-2">
        <li
          v-for="(item, i) in itens"
          :key="item.chave"
          role="option"
          :aria-selected="i === indice"
          class="flex cursor-pointer items-center justify-between gap-3 rounded-lg px-3 py-2.5 transition-colors"
          :class="i === indice ? 'bg-slate-900 text-white dark:bg-slate-100 dark:text-slate-900' : 'text-slate-800 hover:bg-slate-100 dark:text-slate-200 dark:hover:bg-slate-800'"
          @mouseenter="indice = i"
          @mousedown.prevent="ir(item)"
        >
          <span class="min-w-0">
            <span class="block truncate text-sm font-medium">{{ item.rotulo }}</span>
            <span class="block truncate text-xs opacity-70">{{ item.detalhe }}</span>
          </span>
          <span class="shrink-0 text-[11px] font-semibold uppercase tracking-wider opacity-60">{{ item.tag }}</span>
        </li>
        <li v-if="!itens.length" class="px-3 py-6 text-center text-sm text-slate-500">Nada encontrado.</li>
      </ul>
      <p class="border-t border-slate-200 px-4 py-2 text-[11px] text-slate-500 dark:border-slate-800">↑ ↓ para navegar · Enter para abrir · Ctrl K para fechar</p>
    </div>
  </div>
</template>
