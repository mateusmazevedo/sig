<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter, RouterLink } from 'vue-router'
import BotaoExportarPdf from '@/components/ui/BotaoExportarPdf.vue'
import EstadoVazio from '@/components/ui/EstadoVazio.vue'
import Paginacao from '@/components/ui/Paginacao.vue'
import { listarContratos } from '@/services/contratosService'
import { buscarAlertas } from '@/services/painelService'
import type { AlertasVencimento, ContratoItem, StatusContrato } from '@/types/api'
import { formatarMoedaCompacta } from '@/utils/format'
import { ROTULO_NIVEL_ADITIVO, ROTULO_STATUS_CONTRATO, rotuloVencimento, tomVencimento } from '@/utils/contratos'

/**
 * Contratos do municipio. Duas leituras:
 *  - padrao: lista paginada, filtrada por status, do vencimento mais proximo para o mais distante;
 *  - ?venceEm=30|60|90 (vindo do painel): so os vigentes que vencem dentro desse prazo.
 * O backend nao filtra por vencimento; como a lista vem ordenada por vencimento, a faixa e um prefixo
 * da ordem: basta buscar a janela inicial e cortar. Conferimos a contagem com o alerta do painel.
 */
const route = useRoute()
const router = useRouter()

const TAMANHO_PAGINA = 20
const JANELA_FAIXA = 100
const FAIXAS = [30, 60, 90] as const
type Faixa = (typeof FAIXAS)[number]

const STATUS_OPCOES: { valor: StatusContrato | ''; rotulo: string }[] = [
  { valor: 'VIGENTE', rotulo: 'Vigentes' },
  { valor: 'SUSPENSO', rotulo: 'Suspensos' },
  { valor: 'ENCERRADO', rotulo: 'Encerrados' },
  { valor: '', rotulo: 'Todos' },
]

const faixa = computed<Faixa | null>(() => {
  const v = Number(route.query.venceEm)
  return (FAIXAS as readonly number[]).includes(v) ? (v as Faixa) : null
})

const status = ref<StatusContrato | ''>('VIGENTE')
const pagina = ref(0)
const itens = ref<ContratoItem[]>([])
const total = ref(0)
const totalPaginas = ref(0)
const carregando = ref(true)
const erro = ref(false)
const alertas = ref<AlertasVencimento | null>(null)
/** Quantos contratos a faixa deveria mostrar (contagem do painel) e quantos a lista de fato trouxe. */
const parcial = ref<{ mostrando: number; esperado: number } | null>(null)

const titulo = computed(() => (faixa.value ? `Vencem em até ${faixa.value} dias` : 'Contratos e aditivos'))

function contagemDaFaixa(n: Faixa): number | null {
  const a = alertas.value
  if (!a) return null
  return n === 30 ? a.ate30Dias : n === 60 ? a.ate60Dias : a.ate90Dias
}

async function carregar() {
  carregando.value = true
  erro.value = false
  parcial.value = null
  try {
    if (faixa.value) {
      const n = faixa.value
      const janela = await listarContratos({ status: 'VIGENTE', pagina: 0, tamanho: JANELA_FAIXA, ordenacao: 'vigenciaFimAtual,asc' })
      // "vencidos" (dias < 0) ficam de fora: o painel os conta a parte
      const dentro = janela.conteudo.filter((c) => c.diasParaVencimento >= 0 && c.diasParaVencimento <= n)
      itens.value = dentro
      total.value = dentro.length
      totalPaginas.value = 1
      const esperado = contagemDaFaixa(n)
      if (esperado !== null && esperado !== dentro.length) parcial.value = { mostrando: dentro.length, esperado }
    } else {
      const pag = await listarContratos({ status: status.value || undefined, pagina: pagina.value, tamanho: TAMANHO_PAGINA })
      itens.value = pag.conteudo
      total.value = pag.total
      totalPaginas.value = pag.totalPaginas
    }
  } catch {
    erro.value = true
  } finally {
    carregando.value = false
  }
}

async function carregarAlertas() {
  try {
    alertas.value = await buscarAlertas(true)
  } catch {
    alertas.value = null
  }
}

function escolherStatus(valor: StatusContrato | '') {
  status.value = valor
  pagina.value = 0
  void carregar()
}

function mudarPagina(nova: number) {
  pagina.value = nova
  void carregar()
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function abrirFaixa(n: Faixa | null) {
  void router.replace({ name: 'contratos', query: n ? { venceEm: String(n) } : {} })
}

watch(faixa, () => {
  pagina.value = 0
  void carregar()
})

onMounted(() => {
  void carregarAlertas()
  void carregar()
})

/** Contagens acumuladas, como o painel: "ate 60" inclui os de "ate 30". Mesmo numero que a lista mostra ao filtrar. */
const tiles = computed(() => {
  const a = alertas.value
  return [
    { faixa: 30 as Faixa, rotulo: 'Vencem em até 30 dias', valor: a?.ate30Dias, tom: 'critico' as const },
    { faixa: 60 as Faixa, rotulo: 'Vencem em até 60 dias', valor: a?.ate60Dias, tom: 'atencao' as const },
    { faixa: 90 as Faixa, rotulo: 'Vencem em até 90 dias', valor: a?.ate90Dias, tom: 'normal' as const },
  ]
})

const CLASSE_TOM = {
  critico: 'text-red-700 dark:text-red-300',
  atencao: 'text-amber-800 dark:text-amber-300',
  normal: 'text-slate-700 dark:text-slate-300',
} as const

const CLASSE_CHIP_TOM = {
  critico: 'badge-critico',
  atencao: 'badge-alerta',
  normal: 'badge-neutro',
} as const

function tomDoContrato(c: ContratoItem) {
  if (c.diasParaVencimento < 0) return 'critico' as const
  return tomVencimento(c.diasParaVencimento)
}
</script>

<template>
  <div class="relative min-h-dvh overflow-x-clip">
    <main class="relative mx-auto max-w-5xl px-4 pb-[calc(env(safe-area-inset-bottom)+3rem)] pt-8 sm:px-6 sm:pt-10 lg:px-8">
      <p class="rotulo-secao">Contratos</p>
      <div class="mt-3 flex flex-wrap items-end justify-between gap-4">
        <div class="min-w-0">
          <h1 class="titulo-pagina">{{ titulo }}</h1>
          <p class="mt-2 max-w-2xl text-sm text-slate-600 dark:text-slate-400">
            Contratos vigentes do município, do vencimento mais próximo para o mais distante. Abra um contrato para ver os valores, a vigência e os aditivos.
          </p>
        </div>
        <div class="flex shrink-0 flex-wrap items-center gap-2">
          <BotaoExportarPdf rota="/api/v1/contratos/exportar" :params="{ status: status || undefined }" nome-padrao="contratos.pdf" rotulo="Baixar relatório" />
          <RouterLink :to="{ name: 'comprovantes' }" class="botao-vidro shrink-0">Comprovantes</RouterLink>
        </div>
      </div>

      <!-- faixas de vencimento: mesmos numeros do painel do prefeito -->
      <nav class="mt-8 grid grid-cols-1 gap-3 sm:grid-cols-3" aria-label="Filtrar por prazo de vencimento">
        <button
          v-for="t in tiles"
          :key="t.faixa"
          type="button"
          class="vidro rounded-2xl p-4 text-left transition hover:bg-slate-50 dark:hover:bg-slate-700"
          :class="faixa === t.faixa ? 'ring-2 ring-primary/60' : ''"
          :aria-pressed="faixa === t.faixa"
          @click="abrirFaixa(faixa === t.faixa ? null : t.faixa)"
        >
          <p class="text-xs font-semibold uppercase tracking-wide text-slate-500 dark:text-slate-400">{{ t.rotulo }}</p>
          <p class="mt-2 text-3xl font-bold tabular-nums" :class="CLASSE_TOM[t.tom]">
            <span v-if="t.valor !== undefined">{{ t.valor }}</span>
            <span v-else class="inline-block h-7 w-10 animate-pulse rounded bg-slate-200 align-middle dark:bg-slate-800" aria-hidden="true" />
          </p>
          <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">{{ t.valor === 1 ? 'contrato' : 'contratos' }}</p>
        </button>
      </nav>
      <p v-if="alertas && alertas.vencidosSemEncerramento > 0" class="mt-3 text-sm font-medium text-red-700 dark:text-red-300">
        {{ alertas.vencidosSemEncerramento }} {{ alertas.vencidosSemEncerramento === 1 ? 'contrato já passou do prazo sem encerramento' : 'contratos já passaram do prazo sem encerramento' }}.
      </p>

      <!-- filtros -->
      <div class="mt-8 flex flex-wrap items-center justify-between gap-3">
        <div v-if="!faixa" class="inline-flex flex-wrap gap-1 rounded-xl bg-slate-50 p-1 ring-1 ring-inset ring-slate-200 dark:bg-slate-900 dark:ring-slate-600" role="group" aria-label="Status">
          <button
            v-for="o in STATUS_OPCOES"
            :key="o.rotulo"
            type="button"
            class="rounded-lg px-3 py-1.5 text-sm font-medium transition"
            :class="status === o.valor ? 'bg-white text-slate-900 shadow-sm dark:bg-white/15 dark:text-slate-50' : 'text-slate-600 hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-100'"
            :aria-pressed="status === o.valor"
            @click="escolherStatus(o.valor)"
          >
            {{ o.rotulo }}
          </button>
        </div>
        <div v-else class="flex items-center gap-2">
          <span class="text-sm text-slate-600 dark:text-slate-400">Vigentes com vencimento em até {{ faixa }} dias</span>
          <button type="button" class="text-sm font-medium text-primary underline-offset-4 hover:underline" @click="abrirFaixa(null)">Limpar filtro</button>
        </div>
        <p v-if="!carregando && !erro" class="text-sm text-slate-500 dark:text-slate-400">{{ total }} {{ total === 1 ? 'contrato' : 'contratos' }}</p>
      </div>

      <p v-if="parcial" role="status" class="mt-3 rounded-xl bg-amber-400/10 p-3 text-sm text-amber-900 ring-1 ring-inset ring-amber-400/30 dark:text-amber-200">
        A lista mostra {{ parcial.mostrando }} de {{ parcial.esperado }} contratos desta faixa. Há mais contratos do que cabem nesta leitura; use os filtros de status para ver o restante.
      </p>

      <!-- estados -->
      <div v-if="carregando" class="mt-4 space-y-3" aria-busy="true">
        <div v-for="n in 4" :key="n" class="h-24 animate-pulse rounded-2xl bg-slate-50 ring-1 ring-inset ring-slate-200  dark:bg-slate-900 dark:ring-slate-600" />
      </div>

      <div v-else-if="erro" class="vidro mt-6 rounded-2xl p-6 text-center">
        <p class="text-lg font-semibold text-slate-900 dark:text-slate-100">Não foi possível carregar os contratos</p>
        <button type="button" class="botao-primario mt-4" @click="carregar">Tentar novamente</button>
      </div>

      <div v-else-if="itens.length === 0" class="vidro mt-6 rounded-2xl">
        <EstadoVazio
          variante="sem-resultados"
          :titulo="faixa ? 'Nenhum contrato vence nesse prazo' : 'Nenhum contrato com este status'"
          :descricao="faixa ? 'Os contratos vigentes estão com prazo mais longo. Isso é bom sinal.' : 'Troque o filtro de status para ver outros contratos.'"
        />
      </div>

      <ul v-else class="mt-4 space-y-3" aria-label="Lista de contratos">
        <li v-for="c in itens" :key="c.id">
          <RouterLink
            :to="{ name: 'contrato', params: { id: c.id } }"
            class="vidro group flex flex-col gap-3 rounded-2xl p-4 transition hover:bg-slate-50 sm:flex-row sm:items-center sm:justify-between sm:p-5 dark:hover:bg-slate-700"
          >
            <div class="min-w-0 flex-1">
              <p class="flex flex-wrap items-center gap-2 text-sm font-semibold text-slate-900 dark:text-slate-100">
                Contrato {{ c.numero }}/{{ c.ano }}
                <span class="rounded-md bg-slate-900/5 px-1.5 py-0.5 text-[11px] font-medium text-slate-600 dark:bg-slate-900 dark:text-slate-400">{{ ROTULO_STATUS_CONTRATO[c.status] }}</span>
              </p>
              <p class="mt-1 line-clamp-2 text-base text-slate-800 dark:text-slate-200">{{ c.objeto }}</p>
              <p class="mt-1 truncate text-sm text-slate-500 dark:text-slate-400">{{ c.fornecedorRazaoSocial }} · {{ c.secretariaNome }}</p>
            </div>
            <div class="flex shrink-0 flex-wrap items-center gap-2 sm:flex-col sm:items-end">
              <span class="badge" :class="CLASSE_CHIP_TOM[tomDoContrato(c)]">
                {{ rotuloVencimento(c.diasParaVencimento) }}
              </span>
              <span class="text-sm font-medium tabular-nums text-slate-700 dark:text-slate-300">{{ formatarMoedaCompacta(c.valorAtual) }}</span>
              <span v-if="c.nivelAlertaAditivo !== 'NORMAL'" class="text-xs font-medium" :class="c.nivelAlertaAditivo === 'ATENCAO' ? 'text-amber-800 dark:text-amber-300' : 'text-red-700 dark:text-red-300'">
                {{ ROTULO_NIVEL_ADITIVO[c.nivelAlertaAditivo] }}
              </span>
            </div>
          </RouterLink>
        </li>
      </ul>

      <div v-if="!faixa && totalPaginas > 1" class="mt-6">
        <Paginacao :pagina="pagina" :total-paginas="totalPaginas" :total="total" :tamanho="TAMANHO_PAGINA" :desabilitado="carregando" @mudar="mudarPagina" />
      </div>
    </main>
  </div>
</template>
