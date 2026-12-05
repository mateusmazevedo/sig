<script setup lang="ts">
import BotaoVoltar from '@/components/ui/BotaoVoltar.vue'
import { computed, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import EstadoVazio from '@/components/ui/EstadoVazio.vue'
import Paginacao from '@/components/ui/Paginacao.vue'
import { listarProcessos } from '@/services/processoService'
import type { ProcessoResumo } from '@/types/api'
import { formatarDataHora } from '@/utils/format'
import { rotuloFluxo } from '@/utils/processo'

/**
 * Processos em tramitacao do municipio, do prazo mais curto para o mais longo. Cada cartao abre o detalhe
 * (linha do tempo). Listagem minima: sem filtros ainda; o backend ja aceita tipo e status quando precisar.
 */
const TAMANHO_PAGINA = 20

const itens = ref<ProcessoResumo[]>([])
const pagina = ref(0)
const totalPaginas = ref(0)
const total = ref(0)
const carregando = ref(true)
const erro = ref(false)

async function carregar() {
  carregando.value = true
  erro.value = false
  try {
    const pag = await listarProcessos({ pagina: pagina.value, tamanho: TAMANHO_PAGINA })
    itens.value = pag.conteudo
    totalPaginas.value = pag.totalPaginas
    total.value = pag.total
  } catch {
    erro.value = true
  } finally {
    carregando.value = false
  }
}

function mudarPagina(nova: number) {
  pagina.value = nova
  void carregar()
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

onMounted(carregar)

type Tom = 'critico' | 'atencao' | 'normal'

/** Prazo vencido e critico; ate 24 h, atencao; o resto segue normal. Sem prazo, nada a destacar. */
function tomDoPrazo(p: ProcessoResumo): Tom {
  if (!p.prazoFinal) return 'normal'
  const restante = new Date(p.prazoFinal).getTime() - Date.now()
  if (restante < 0) return 'critico'
  return restante < 24 * 3600_000 ? 'atencao' : 'normal'
}

const CLASSE_TOM: Record<Tom, string> = {
  critico: 'badge-critico',
  atencao: 'badge-alerta',
  normal: 'badge-neutro',
}

function rotuloPrazo(p: ProcessoResumo): string {
  if (!p.prazoFinal) return 'Sem prazo'
  const restante = new Date(p.prazoFinal).getTime() - Date.now()
  if (restante < 0) return 'Prazo vencido'
  return `Prazo ${formatarDataHora(p.prazoFinal)}`
}

const semProcessos = computed(() => !carregando.value && !erro.value && itens.value.length === 0)
</script>

<template>
  <div class="relative min-h-dvh overflow-x-clip">
    <main class="relative mx-auto max-w-5xl px-4 pb-[calc(env(safe-area-inset-bottom)+3rem)] pt-8 sm:px-6 sm:pt-10 lg:px-8">
      <BotaoVoltar />

      <p class="mt-6 rotulo-secao">Processos</p>
      <h1 class="mt-3 titulo-pagina">Processos em tramitação</h1>
      <p class="mt-2 max-w-2xl text-sm text-slate-600 dark:text-slate-400">
        Do prazo mais curto para o mais longo. Abra um processo para ver por onde ele passou e em que mesa está agora.
      </p>

      <div v-if="carregando" class="mt-6 space-y-3" aria-busy="true">
        <div v-for="n in 4" :key="n" class="h-24 animate-pulse rounded-2xl bg-slate-50 ring-1 ring-inset ring-slate-200  dark:bg-slate-900 dark:ring-slate-600" />
      </div>

      <div v-else-if="erro" class="vidro mt-6 rounded-2xl p-6 text-center">
        <p class="text-lg font-semibold text-slate-900 dark:text-slate-100">Não foi possível carregar os processos</p>
        <button type="button" class="botao-primario mt-4" @click="carregar">Tentar novamente</button>
      </div>

      <div v-else-if="semProcessos" class="vidro mt-6 rounded-2xl">
        <EstadoVazio
          variante="vazio"
          titulo="Nenhum processo em tramitação"
          descricao="Quando um processo for aberto no município, ele aparece aqui."
        />
      </div>

      <template v-else>
        <p class="mt-6 text-right text-sm text-slate-500 dark:text-slate-400">{{ total }} {{ total === 1 ? 'processo' : 'processos' }}</p>

        <ul class="mt-3 space-y-3" aria-label="Lista de processos">
          <li v-for="p in itens" :key="p.id">
            <RouterLink
              :to="{ name: 'processo', params: { id: p.id } }"
              class="vidro group flex flex-col gap-3 rounded-2xl p-4 transition hover:bg-slate-50 sm:flex-row sm:items-center sm:justify-between sm:p-5 dark:hover:bg-slate-700"
            >
              <div class="min-w-0 flex-1">
                <p class="flex flex-wrap items-center gap-2 text-sm font-semibold text-slate-900 dark:text-slate-100">
                  Processo {{ p.numero }}
                  <span class="rounded-md bg-slate-900/5 px-1.5 py-0.5 text-[11px] font-medium text-slate-600 dark:bg-slate-900 dark:text-slate-400">{{ rotuloFluxo(p.tipo) }}</span>
                  <span v-if="p.prioridade === 'VIP'" class="rounded-md bg-primary/10 px-1.5 py-0.5 text-[11px] font-semibold uppercase tracking-wide text-primary">VIP</span>
                </p>
                <p class="mt-1 line-clamp-2 text-base text-slate-800 dark:text-slate-200">{{ p.assunto }}</p>
                <p class="mt-1 truncate text-sm text-slate-500 dark:text-slate-400">
                  {{ rotuloFluxo(p.statusAtual) }} · na mesa: {{ rotuloFluxo(p.mesaAtual) }}
                </p>
              </div>
              <div class="flex shrink-0 items-center">
                <span class="badge" :class="CLASSE_TOM[tomDoPrazo(p)]">
                  {{ rotuloPrazo(p) }}
                </span>
              </div>
            </RouterLink>
          </li>
        </ul>

        <div v-if="totalPaginas > 1" class="mt-6">
          <Paginacao :pagina="pagina" :total-paginas="totalPaginas" :total="total" :tamanho="TAMANHO_PAGINA" :desabilitado="carregando" @mudar="mudarPagina" />
        </div>
      </template>
    </main>
  </div>
</template>
