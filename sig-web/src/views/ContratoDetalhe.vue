<script setup lang="ts">
import BotaoExportarPdf from '@/components/ui/BotaoExportarPdf.vue'
import BotaoVoltar from '@/components/ui/BotaoVoltar.vue'
import { computed, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { buscarContrato, listarAditivos } from '@/services/contratosService'
import type { AditivoItem, ContratoItem } from '@/types/api'
import { formatarMoeda, formatarMoedaCompacta } from '@/utils/format'
import { rotuloFluxo } from '@/utils/processo'
import {
  ROTULO_NIVEL_ADITIVO,
  ROTULO_STATUS_ADITIVO,
  ROTULO_STATUS_CONTRATO,
  ROTULO_TIPO_ADITIVO,
  formatarDataIso,
  percentualDoLimite,
  rotuloVencimento,
  tomVencimento,
} from '@/utils/contratos'

const route = useRoute()
const id = computed(() => String(route.params.id))

const contrato = ref<ContratoItem | null>(null)
const aditivos = ref<AditivoItem[]>([])
const carregando = ref(true)
const erro = ref(false)

async function carregar() {
  carregando.value = true
  erro.value = false
  try {
    const [c, a] = await Promise.all([buscarContrato(id.value), listarAditivos(id.value)])
    contrato.value = c
    // o mais recente primeiro: e o que o gestor procura
    aditivos.value = [...a].sort((x, y) => y.numeroAditivo - x.numeroAditivo)
  } catch {
    erro.value = true
  } finally {
    carregando.value = false
  }
}

watch(id, carregar)
onMounted(carregar)

const percentual = computed(() => (contrato.value ? percentualDoLimite(contrato.value.acrescimoAcumulado, contrato.value.limiteAcrescimoValor) : 0))

const CLASSE_BARRA: Record<string, string> = {
  NORMAL: 'bg-emerald-500',
  ATENCAO: 'bg-amber-400',
  CRITICO: 'bg-red-500',
  ESGOTADO: 'bg-red-700',
}

const CLASSE_TOM: Record<'critico' | 'atencao' | 'normal', string> = {
  critico: 'text-red-700 dark:text-red-300',
  atencao: 'text-amber-800 dark:text-amber-300',
  normal: 'text-slate-900 dark:text-slate-50',
}

const tomVencimentoAtual = computed(() => {
  const c = contrato.value
  if (!c) return 'normal' as const
  return c.diasParaVencimento < 0 ? ('critico' as const) : tomVencimento(c.diasParaVencimento)
})
</script>

<template>
  <div class="relative min-h-dvh overflow-x-clip">
    <main class="relative mx-auto max-w-5xl px-4 pb-[calc(env(safe-area-inset-bottom)+3rem)] pt-8 sm:px-6 sm:pt-10 lg:px-8">
      <BotaoVoltar :para="{ name: 'contratos' }" rotulo="Voltar para contratos" />

      <div v-if="carregando" class="mt-6 space-y-4" aria-busy="true">
        <div class="h-28 animate-pulse rounded-2xl bg-slate-50 ring-1 ring-inset ring-slate-200  dark:bg-slate-900 dark:ring-slate-600" />
        <div class="grid gap-4 md:grid-cols-3">
          <div v-for="n in 3" :key="n" class="h-40 animate-pulse rounded-2xl bg-slate-50 ring-1 ring-inset ring-slate-200  dark:bg-slate-900 dark:ring-slate-600" />
        </div>
      </div>

      <div v-else-if="erro || !contrato" class="vidro mt-6 rounded-2xl p-6 text-center">
        <p class="text-lg font-semibold text-slate-900 dark:text-slate-100">Contrato não encontrado</p>
        <p class="mt-2 text-sm text-slate-600 dark:text-slate-400">Ele não existe ou não pertence a este município.</p>
        <button type="button" class="botao-primario mt-4" @click="carregar">Tentar novamente</button>
      </div>

      <template v-else>
        <!-- cabecalho -->
        <header class="mt-6">
          <p class="rotulo-secao">Contrato {{ contrato.numero }}/{{ contrato.ano }} · {{ contrato.secretariaNome }}</p>
          <h1 class="mt-3 titulo-pagina leading-snug">{{ contrato.objeto }}</h1>
          <div class="mt-4 flex flex-wrap items-center gap-2 text-sm">
            <span class="badge badge-neutro">
              {{ ROTULO_STATUS_CONTRATO[contrato.status] }}
            </span>
            <span class="text-slate-600 dark:text-slate-400">{{ contrato.fornecedorRazaoSocial }}</span>
          </div>
          <div class="mt-5 flex flex-wrap items-center gap-2">
            <RouterLink
              :to="{ name: 'comprovantes', query: { contratoId: contrato.id } }"
              class="botao-vidro"
            >
              Comprovantes deste contrato
            </RouterLink>
            <BotaoExportarPdf
              :rota="`/api/v1/contratos/${encodeURIComponent(contrato.id)}/dossie-tce`"
              :nome-padrao="`dossie-tce-contrato-${contrato.numero}-${contrato.ano}.pdf`"
              rotulo="Gerar Dossiê TCE" icone="escudo" />
          </div>
        </header>

        <!-- indicadores -->
        <section class="mt-8 grid gap-4 md:grid-cols-3" aria-label="Resumo do contrato">
          <!-- valores e limite de acrescimo -->
          <article class="cartao">
            <p class="rotulo-secao">Valor</p>
            <p class="mt-3 text-2xl font-bold tabular-nums text-slate-900 dark:text-slate-50">{{ formatarMoeda(contrato.valorAtual) }}</p>
            <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">Inicial: {{ formatarMoeda(contrato.valorInicial) }}</p>

            <div class="mt-5">
              <div class="flex items-baseline justify-between text-sm">
                <span class="text-slate-600 dark:text-slate-400">Acréscimo usado</span>
                <span class="font-medium tabular-nums text-slate-800 dark:text-slate-200">{{ Math.round(percentual) }}% do limite</span>
              </div>
              <div
                class="mt-2 h-2.5 overflow-hidden rounded-full bg-slate-900/10 dark:bg-white/10"
                role="progressbar"
                :aria-valuenow="Math.round(percentual)"
                aria-valuemin="0"
                aria-valuemax="100"
                :aria-label="`Acréscimo usado: ${Math.round(percentual)}% do limite`"
              >
                <div class="h-full rounded-full transition-[width] duration-500" :class="CLASSE_BARRA[contrato.nivelAlertaAditivo]" :style="{ width: `${percentual}%` }" />
              </div>
              <p class="mt-2 text-sm text-slate-700 dark:text-slate-300">
                {{ ROTULO_NIVEL_ADITIVO[contrato.nivelAlertaAditivo] }} · saldo de {{ formatarMoedaCompacta(Math.max(contrato.saldoAcrescimo, 0)) }}
              </p>
            </div>
          </article>

          <!-- vigencia -->
          <article class="cartao">
            <p class="rotulo-secao">Vigência</p>
            <p class="mt-3 text-sm text-slate-600 dark:text-slate-400">Fim atual</p>
            <p class="text-2xl font-bold tabular-nums" :class="CLASSE_TOM[tomVencimentoAtual]">{{ formatarDataIso(contrato.vigenciaFimAtual) }}</p>
            <p class="mt-2 text-sm font-medium" :class="CLASSE_TOM[tomVencimentoAtual]">{{ rotuloVencimento(contrato.diasParaVencimento) }}</p>
            <dl class="mt-5 grid grid-cols-2 gap-3 text-sm">
              <div>
                <dt class="text-slate-500 dark:text-slate-400">Início</dt>
                <dd class="font-medium tabular-nums text-slate-800 dark:text-slate-200">{{ formatarDataIso(contrato.vigenciaInicio) }}</dd>
              </div>
              <div>
                <dt class="text-slate-500 dark:text-slate-400">Limite legal</dt>
                <dd class="font-medium tabular-nums text-slate-800 dark:text-slate-200">{{ formatarDataIso(contrato.vigenciaMaximaLegal) }}</dd>
              </div>
            </dl>
          </article>

          <!-- responsaveis -->
          <article class="cartao">
            <p class="rotulo-secao">Responsáveis</p>
            <dl class="mt-3 space-y-4 text-sm">
              <div>
                <dt class="text-slate-500 dark:text-slate-400">Gestor do contrato</dt>
                <dd class="mt-0.5 font-medium text-slate-900 dark:text-slate-100">{{ contrato.gestorUsuario ?? 'Não designado' }}</dd>
              </div>
              <div>
                <dt class="text-slate-500 dark:text-slate-400">Fiscal</dt>
                <dd class="mt-0.5 font-medium text-slate-900 dark:text-slate-100">{{ contrato.fiscalUsuario ?? 'Não designado' }}</dd>
              </div>
              <div>
                <dt class="text-slate-500 dark:text-slate-400">Modalidade</dt>
                <dd class="mt-0.5 font-medium text-slate-900 dark:text-slate-100">{{ rotuloFluxo(contrato.modalidade) }}</dd>
              </div>
            </dl>
          </article>
        </section>

        <!-- aditivos -->
        <section class="mt-10" aria-labelledby="titulo-aditivos">
          <div class="flex items-baseline justify-between gap-3">
            <h2 id="titulo-aditivos" class="titulo-secao">Aditivos</h2>
            <p class="text-sm text-slate-500 dark:text-slate-400">{{ aditivos.length }} {{ aditivos.length === 1 ? 'registrado' : 'registrados' }}</p>
          </div>

          <div v-if="aditivos.length === 0" class="vidro mt-4 rounded-2xl p-6 text-center text-sm text-slate-600 dark:text-slate-400">
            Nenhum aditivo registrado neste contrato. O valor e o prazo são os do contrato original.
          </div>

          <ol v-else class="mt-4 space-y-3">
            <li v-for="a in aditivos" :key="a.id" class="vidro rounded-2xl p-5">
              <div class="flex flex-wrap items-center justify-between gap-2">
                <p class="text-base font-semibold text-slate-900 dark:text-slate-100">
                  {{ a.numeroAditivo }}º aditivo · {{ ROTULO_TIPO_ADITIVO[a.tipo] }}
                </p>
                <span
                  class="badge"
                  :class="a.status === 'VIGENTE' ? 'badge-sucesso' : a.status === 'CANCELADO' ? 'badge-neutro' : 'badge-alerta'"
                >
                  {{ ROTULO_STATUS_ADITIVO[a.status] }}
                </span>
              </div>
              <dl class="mt-3 grid gap-3 text-sm sm:grid-cols-3">
                <div>
                  <dt class="text-slate-500 dark:text-slate-400">Assinado em</dt>
                  <dd class="font-medium tabular-nums text-slate-800 dark:text-slate-200">{{ formatarDataIso(a.dataAssinatura) }}</dd>
                </div>
                <div v-if="a.valorVariacao !== null">
                  <dt class="text-slate-500 dark:text-slate-400">Variação de valor</dt>
                  <dd class="font-medium tabular-nums text-slate-800 dark:text-slate-200">{{ formatarMoeda(a.valorVariacao) }}</dd>
                </div>
                <div v-if="a.novaVigenciaFim">
                  <dt class="text-slate-500 dark:text-slate-400">Nova vigência até</dt>
                  <dd class="font-medium tabular-nums text-slate-800 dark:text-slate-200">{{ formatarDataIso(a.novaVigenciaFim) }}</dd>
                </div>
              </dl>
              <p class="mt-3 text-sm text-slate-700 dark:text-slate-300">{{ a.justificativa }}</p>
              <p v-if="a.baseLegal" class="mt-2 text-xs text-slate-500 dark:text-slate-400">Base legal: {{ a.baseLegal }}</p>
            </li>
          </ol>
        </section>
      </template>
    </main>
  </div>
</template>
