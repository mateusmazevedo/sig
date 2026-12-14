<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { buscarGlobal, ROTULO_TIPO_BUSCA, type ResultadoBusca } from '@/services/buscaService'

/**
 * Busca unica no topo. Atalho "/" (fora de campos de texto) foca o campo. Resultado abre a tela do item.
 * Mostra so o que o papel pode ver: quem nao ve um dominio nao recebe nenhum item dele.
 */
const router = useRouter()
const termo = ref('')
const resultados = ref<ResultadoBusca[]>([])
const buscando = ref(false)
const aviso = ref<string | null>(null)
const aberto = ref(false)
const campo = ref<HTMLInputElement | null>(null)
let timer: ReturnType<typeof setTimeout> | undefined
let seq = 0

watch(termo, (v) => {
  clearTimeout(timer)
  const q = v.trim()
  aviso.value = null
  if (q.length < 2) {
    resultados.value = []
    buscando.value = false
    return
  }
  buscando.value = true
  timer = setTimeout(async () => {
    const minha = ++seq
    try {
      const r = await buscarGlobal(q)
      if (minha === seq) resultados.value = r
    } catch {
      if (minha === seq) aviso.value = 'Não foi possível buscar agora.'
    } finally {
      if (minha === seq) buscando.value = false
    }
  }, 250)
})

/** Fecha depois de um instante, para o clique num resultado ainda chegar. */
function fecharAoSair() {
  setTimeout(() => (aberto.value = false), 150)
}

function abrir(r: ResultadoBusca) {
  termo.value = ''
  resultados.value = []
  aberto.value = false
  router.push(r.rota)
}

const aoTeclar = (e: KeyboardEvent) => {
  const alvo = e.target as HTMLElement | null
  const editando = alvo && (alvo.tagName === 'INPUT' || alvo.tagName === 'TEXTAREA' || alvo.isContentEditable)
  if (e.key === '/' && !editando) {
    e.preventDefault()
    campo.value?.focus()
  }
  if (e.key === 'Escape') aberto.value = false
}
onMounted(() => window.addEventListener('keydown', aoTeclar))
onBeforeUnmount(() => {
  window.removeEventListener('keydown', aoTeclar)
  clearTimeout(timer)
})
</script>

<template>
  <div class="relative w-full max-w-xl" role="search">
    <label class="sr-only" for="busca-global">Buscar processo, contrato ou licitação</label>
    <input
      id="busca-global"
      ref="campo"
      v-model="termo"
      type="search"
      autocomplete="off"
      class="campo w-full"
      placeholder="Buscar processo, contrato, fornecedor ou licitação   ( / )"
      @focus="aberto = true"
      @blur="fecharAoSair"
    />
    <div
      v-if="aberto && termo.trim().length >= 2"
      class="absolute left-0 right-0 top-full z-40 mt-2 overflow-hidden rounded-xl border border-slate-200 bg-white shadow-lg dark:border-slate-800 dark:bg-slate-900"
    >
      <p v-if="buscando" class="px-4 py-3 text-sm text-slate-500">Buscando…</p>
      <p v-else-if="aviso" class="px-4 py-3 text-sm text-red-700 dark:text-red-300">{{ aviso }}</p>
      <p v-else-if="!resultados.length" class="px-4 py-3 text-sm text-slate-500">Nada encontrado para "{{ termo.trim() }}".</p>
      <ul v-else class="max-h-96 divide-y divide-slate-100 overflow-y-auto dark:divide-slate-800">
        <li v-for="(r, i) in resultados" :key="i">
          <button type="button" class="flex w-full flex-col items-start gap-0.5 px-4 py-3 text-left hover:bg-slate-50 dark:hover:bg-slate-800" @mousedown.prevent="abrir(r)">
            <span class="text-[11px] font-semibold uppercase tracking-wider text-slate-500">{{ ROTULO_TIPO_BUSCA[r.tipo] }}</span>
            <span class="text-sm font-medium text-slate-900 dark:text-slate-100">{{ r.titulo }}</span>
            <span class="line-clamp-1 text-xs text-slate-500">{{ r.subtitulo }}</span>
          </button>
        </li>
      </ul>
    </div>
  </div>
</template>
