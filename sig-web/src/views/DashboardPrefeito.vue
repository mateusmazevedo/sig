<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import LrfGauge from '@/components/LrfGauge.vue'
import RiscoParalisacao from '@/components/RiscoParalisacao.vue'
import CartaoAntiGaveta from '@/components/painel/CartaoAntiGaveta.vue'
import CartaoVolumeDespachos from '@/components/painel/CartaoVolumeDespachos.vue'
import BotaoExportarPdf from '@/components/ui/BotaoExportarPdf.vue'
import NumeroAnimado from '@/components/ui/NumeroAnimado.vue'
import Sparkline from '@/components/ui/Sparkline.vue'
import { buscarHistoricoLrf, type PontoLrf } from '@/services/painelService'
import { buscarFilaDespacho } from '@/services/despachoService'
import { buscarProjecaoFiscal, buscarRadarContratos, ROTA_BRIEFING } from '@/services/painelService'
import { acaoDoRadar, BADGE_PRIORIDADE, BADGE_RISCO, CAIXA_RISCO, posicoesDaBarra, porGravidade, ROTULO_PRIORIDADE, ROTULO_RISCO, seloMinimo, seloPessoal } from '@/utils/termometro'
import type { FilaDespacho, ProjecaoFiscal, RadarContratos } from '@/types/api'
import { usePainelDeBolso } from '@/composables/usePainelDeBolso'
import { useTheme } from '@/composables/useTheme'
import { useAuthStore } from '@/stores/authStore'
import { formatarCompetencia, formatarHora, formatarMoeda, formatarMoedaCompacta, formatarPercentual } from '@/utils/format'

const router = useRouter()
const auth = useAuthStore()
const { tema } = useTheme()
const { lrf, resumo, antiGaveta, antiGavetaResumo, erroAntiGaveta, carregando, erroLrf, semLrf, erroResumo, ultimaAtualizacao, online, carregar } = usePainelDeBolso()

const saudacao = computed(() => {
  const hora = new Date().getHours()
  return hora < 12 ? 'Bom dia' : hora < 18 ? 'Boa tarde' : 'Boa noite'
})

// brasao: se nao houver URL ou a imagem falhar, mostra a inicial do municipio
const brasaoFalhou = ref(false)
const inicial = computed(() => (tema.value?.nome ?? 'SIG').replace(/^Prefeitura (Municipal )?(de|do|da) /i, '').charAt(0))

// quanto ainda cabe sob o limite legal, em reais: a pergunta real do gestor
const folgaReais = computed(() => {
  const l = lrf.value
  return l ? (l.rcl12m * l.limitePct) / 100 - l.despesaPessoal12m : null
})

// Ações pendentes: o que aguarda a decisão do próprio gestor, tirado da fila real de despachos (nada inventado)
const fila = ref<FilaDespacho | null>(null)
const carregandoFila = ref(true)
const erroFila = ref(false)
// Termometro fiscal e Radar de contratos: leituras independentes (uma falhar nao derruba a outra nem o painel)
const projecao = ref<ProjecaoFiscal | null>(null)
const radar = ref<RadarContratos | null>(null)
const podeBriefing = computed(() => auth.temAlgumPapel('PREFEITO', 'CONTROLE_INTERNO', 'FINANCEIRO'))
const minimos = computed(() => porGravidade(projecao.value?.minimos ?? []))
const radarTop = computed(() => radar.value?.itens.slice(0, 5) ?? [])
const sinalTendencia = (v: number) => `${v >= 0 ? '+' : ''}${v.toLocaleString('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
const chipsRadar = computed(() => {
  const r = radar.value?.resumo
  if (!r) return []
  return [
    { chave: 'vencidos', n: r.vencidos, rotulo: 'com vigência vencida', tom: 'badge-critico' },
    { chave: '30', n: r.ate30Dias, rotulo: 'vencem em até 30 dias', tom: 'badge-critico' },
    { chave: '60', n: r.ate60Dias, rotulo: 'em até 60 dias', tom: 'badge-alerta' },
    { chave: '90', n: r.ate90Dias, rotulo: 'em até 90 dias', tom: 'badge-neutro' },
    { chave: 'aditivos', n: r.aditivosNoLimite, rotulo: 'aditivos perto do limite legal', tom: 'badge-alerta' },
    { chave: 'fiscal', n: r.semFiscal, rotulo: 'sem fiscal designado', tom: 'badge-alerta' },
  ].filter((c) => c.n > 0)
})
onMounted(() => {
  buscarProjecaoFiscal().then((p) => (projecao.value = p)).catch(() => (projecao.value = null))
  buscarRadarContratos().then((r) => (radar.value = r)).catch(() => (radar.value = null))
})

onMounted(async () => {
  try {
    fila.value = await buscarFilaDespacho(100)
  } catch {
    erroFila.value = true
  } finally {
    carregandoFila.value = false
  }
})

interface AcaoPendente { chave: string; quantidade: number; atrasados: number; singular: string; plural: string; botao: string }
const acoesPendentes = computed<AcaoPendente[]>(() => {
  const itens = fila.value?.itens ?? []
  const grupo = (testa: (tipo: string) => boolean) => itens.filter((i) => testa(i.tipo))
  const aditivos = grupo((t) => t === 'ADITIVO')
  const pagamentos = grupo((t) => t.includes('PAGAMENTO'))
  const outros = grupo((t) => t !== 'ADITIVO' && !t.includes('PAGAMENTO'))
  const atrasados = (l: typeof itens) => l.filter((i) => i.atrasado).length
  return [
    { chave: 'aditivos', quantidade: aditivos.length, atrasados: atrasados(aditivos), singular: 'Aditivo aguardando sua assinatura', plural: 'Aditivos aguardando sua assinatura', botao: 'Revisar e Assinar' },
    { chave: 'pagamentos', quantidade: pagamentos.length, atrasados: atrasados(pagamentos), singular: 'Autorização de pagamento', plural: 'Autorizações de pagamento', botao: 'Revisar e Autorizar' },
    { chave: 'outros', quantidade: outros.length, atrasados: atrasados(outros), singular: 'Outro processo aguardando decisão', plural: 'Outros processos aguardando decisão', botao: 'Abrir fila' },
  ].filter((a) => a.quantidade > 0)
})

function abrirFaixa(dias: 30 | 60 | 90) {
  void router.push({ name: 'contratos', query: { venceEm: String(dias) } })
}

const historicoLrf = ref<PontoLrf[]>([])
onMounted(async () => {
  try {
    historicoLrf.value = await buscarHistoricoLrf(true)
  } catch {
    historicoLrf.value = []
  }
})
</script>

<template>
  <div class="relative min-h-dvh overflow-x-clip">
    <main class="relative w-full px-4 pb-[calc(env(safe-area-inset-bottom)+2.5rem)] pt-[calc(env(safe-area-inset-top)+1rem)] sm:px-6 sm:pt-8 lg:px-8">
      <!-- ============ cabecalho: marca + saudacao ============ -->
      <header
        class="relative border-b-2 border-slate-900 pb-5 text-slate-900 dark:border-slate-200 dark:text-slate-100"
      >
        <div class="flex flex-wrap items-center gap-x-4 gap-y-4">
          <div class="flex min-w-0 basis-full items-center gap-4 sm:flex-1 sm:basis-0">
          <div class="flex h-14 w-14 shrink-0 items-center justify-center overflow-hidden rounded-sm border border-slate-300 bg-white sm:h-16 sm:w-16 dark:border-slate-600">
            <img
              v-if="tema?.brasaoUrl && !brasaoFalhou"
              :src="tema.brasaoUrl"
              :alt="`Brasão de ${tema.nome}`"
              class="h-full w-full object-contain p-1.5"
              @error="brasaoFalhou = true"
            />
            <span v-else class="text-2xl font-bold text-primary dark:text-slate-700 sm:text-3xl" aria-hidden="true">{{ inicial }}</span>
          </div>

          <div class="min-w-0 flex-1">
            <p class="truncate text-xs font-semibold uppercase tracking-wider text-slate-500 dark:text-slate-400">{{ tema?.nome ?? 'Prefeitura' }}</p>
            <h1 class="mt-1 text-2xl font-semibold tracking-tight sm:truncate">
              {{ saudacao }}<template v-if="auth.primeiroNome">, {{ auth.primeiroNome }}</template>
            </h1>
          </div>
          </div>

          <div class="ml-auto flex shrink-0 flex-wrap items-center gap-2">
            <BotaoExportarPdf
              v-if="podeBriefing"
              destaque
              :rota="ROTA_BRIEFING"
              rotulo="Gerar Briefing Executivo"
              nome-padrao="briefing-executivo.pdf"
            />
            <button type="button" class="botao-vidro !px-0 w-11" aria-label="Atualizar painel" :disabled="carregando" @click="carregar()">
              <svg
                class="h-5 w-5"
                :class="{ 'animate-spin': carregando }"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
                stroke-linecap="round"
                stroke-linejoin="round"
                aria-hidden="true"
              >
                <path d="M21 12a9 9 0 1 1-3-6.7" />
                <path d="M21 4v5h-5" />
              </svg>
            </button>
          </div>
        </div>

        <p class="mt-4 flex items-center gap-2 text-sm text-slate-600 dark:text-slate-400">
          <span class="h-2 w-2 rounded-full" :class="online ? 'bg-emerald-600' : 'bg-orange-600'" aria-hidden="true" />
          <template v-if="!online">Sem internet. Mostrando os últimos dados salvos neste aparelho.</template>
          <template v-else-if="ultimaAtualizacao">Atualizado às {{ formatarHora(ultimaAtualizacao) }}</template>
          <template v-else><span class="h-2.5 w-40 animate-pulse rounded-[2px] bg-slate-200 dark:bg-slate-700" aria-label="Carregando o painel" role="status" /></template>
        </p>
      </header>

      <!-- ============ ações pendentes: onde o gestor decide ============ -->
      <section aria-labelledby="titulo-acoes" class="cartao entrada mt-6 !p-0" style="--d: 0">
        <div class="flex flex-wrap items-center justify-between gap-2 border-b border-slate-300 px-5 py-4 dark:border-slate-700">
          <div>
            <p class="rotulo-secao">Sua mesa</p>
            <h2 id="titulo-acoes" class="mt-1 titulo-secao">Ações pendentes</h2>
          </div>
          <span v-if="fila" class="badge" :class="fila.total > 0 ? 'badge-alerta' : 'badge-sucesso'">
            {{ fila.total }} {{ fila.total === 1 ? 'processo aguarda' : 'processos aguardam' }} você
          </span>
        </div>

        <div v-if="carregandoFila" class="space-y-3 p-5" aria-busy="true">
          <div class="h-16 animate-pulse rounded-sm bg-slate-100 dark:bg-slate-900" />
        </div>
        <p v-else-if="erroFila" class="p-5 text-sm text-slate-700 dark:text-slate-300">Não foi possível carregar as ações pendentes.</p>
        <p v-else-if="acoesPendentes.length === 0" class="p-5 text-sm font-medium text-emerald-800 dark:text-slate-300">
          Nenhuma ação pendente. Quando um processo chegar à sua mesa, ele aparece aqui.
        </p>
        <ul v-else class="divide-y divide-slate-200 dark:divide-slate-700">
          <li v-for="a in acoesPendentes" :key="a.chave" class="hover-elevar flex flex-wrap items-center justify-between gap-4 px-5 py-4">
            <div class="flex min-w-0 items-center gap-4">
              <span class="flex h-12 min-w-12 items-center justify-center rounded-sm border border-slate-300 bg-slate-50 px-2 text-2xl font-semibold tabular-nums text-slate-900 dark:border-slate-600 dark:bg-slate-900 dark:text-slate-50"><NumeroAnimado :valor="a.quantidade" /></span>
              <div class="min-w-0">
                <p class="text-base font-semibold text-slate-900 dark:text-slate-100">{{ a.quantidade === 1 ? a.singular : a.plural }}</p>
                <p v-if="a.atrasados > 0" class="mt-0.5"><span class="badge badge-critico">{{ a.atrasados }} com prazo vencido</span></p>
                <p v-else class="mt-0.5 text-sm text-slate-600 dark:text-slate-400">Todos dentro do prazo</p>
              </div>
            </div>
            <RouterLink :to="{ name: 'despachos' }" class="botao-primario">{{ a.botao }}<span aria-hidden="true">→</span></RouterLink>
          </li>
        </ul>

        <!-- Radar de contratos: o que vence, estoura o limite de aditivos ou esta sem fiscal -->
        <div v-if="radar && radar.resumo.total > 0" class="border-t border-slate-300 dark:border-slate-700" aria-labelledby="titulo-radar">
          <div class="flex flex-wrap items-center justify-between gap-3 px-5 pt-4">
            <div>
              <p class="rotulo-secao">Radar de contratos</p>
              <h3 id="titulo-radar" class="mt-1 text-base font-semibold text-slate-900 dark:text-slate-100">
                {{ radar.resumo.total }} {{ radar.resumo.total === 1 ? 'contrato pede' : 'contratos pedem' }} ação
              </h3>
            </div>
            <RouterLink :to="{ name: 'contratos', query: { venceEm: '90' } }" class="text-sm font-semibold text-primary underline-offset-4 hover:underline">Ver contratos →</RouterLink>
          </div>
          <p class="flex flex-wrap gap-2 px-5 pt-3">
            <span v-for="c in chipsRadar" :key="c.chave" class="badge" :class="c.tom">{{ c.n }} {{ c.rotulo }}</span>
          </p>
          <ul class="mt-2 divide-y divide-slate-200 dark:divide-slate-700">
            <li v-for="i in radarTop" :key="i.id" class="flex flex-wrap items-center justify-between gap-4 px-5 py-4">
              <div class="min-w-0 flex-1">
                <p class="flex flex-wrap items-center gap-2 text-sm font-semibold text-slate-900 dark:text-slate-100">
                  <span class="tabular-nums">{{ i.numero }}/{{ i.ano }}</span>
                  <span class="badge" :class="BADGE_PRIORIDADE[i.prioridade]">Prioridade {{ ROTULO_PRIORIDADE[i.prioridade].toLowerCase() }}</span>
                </p>
                <p class="mt-0.5 truncate text-sm text-slate-700 dark:text-slate-300">{{ i.objeto }}</p>
                <p class="mt-0.5 text-xs text-slate-600 dark:text-slate-400">{{ i.secretariaNome }} · {{ i.fornecedor }} · {{ formatarMoedaCompacta(i.valorAtual) }}</p>
                <ul class="mt-1.5 flex flex-wrap gap-x-3 gap-y-0.5 text-sm text-slate-800 dark:text-slate-200">
                  <li v-for="m in i.motivos" :key="m" class="flex items-center gap-1.5"><span class="h-1.5 w-1.5 shrink-0 rounded-full bg-slate-500" aria-hidden="true" />{{ m }}</li>
                </ul>
              </div>
              <RouterLink
                v-if="acaoDoRadar(i).destino === 'despacho'"
                :to="{ name: 'despachos', query: { processo: i.processoId ?? undefined, contrato: i.id } }"
                class="botao-primario"
              >{{ acaoDoRadar(i).rotulo }}<span aria-hidden="true">→</span></RouterLink>
              <RouterLink v-else :to="{ name: 'contrato', params: { id: i.id } }" class="botao-vidro">{{ acaoDoRadar(i).rotulo }}<span aria-hidden="true">→</span></RouterLink>
            </li>
          </ul>
          <p v-if="radar.resumo.total > radarTop.length" class="px-5 pb-4 text-xs text-slate-600 dark:text-slate-400">
            Mostrando os {{ radarTop.length }} mais urgentes de {{ radar.resumo.total }}.
          </p>
        </div>
      </section>

      <div class="mt-6 grid gap-6 lg:grid-cols-5">
        <!-- ============ LRF ============ -->
        <section aria-labelledby="titulo-lrf" class="cartao entrada lg:col-span-3" style="--d: 1">
          <p class="rotulo-secao">Lei de Responsabilidade Fiscal</p>
          <h2 id="titulo-lrf" class="mt-2 titulo-secao">Despesa com pessoal</h2>
          <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">
            Sobre a receita corrente líquida
            <template v-if="lrf">(12 meses até {{ formatarCompetencia(lrf.competencia) }})</template>
          </p>

          <div v-if="carregando && !lrf" class="mt-6" aria-busy="true">
            <div class="mx-auto h-48 w-full max-w-sm animate-pulse bg-slate-100 dark:bg-slate-800" />
          </div>

          <div v-else-if="semLrf" class="mt-6 flex flex-col items-center border border-dashed border-slate-300 px-6 py-10 text-center dark:border-slate-700">
            <span class="flex h-10 w-10 items-center justify-center text-primary">
              <svg class="h-6 w-6" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                <path d="M4 19V9m6 10V5m6 14v-7m4 7H2" />
              </svg>
            </span>
            <p class="mt-4 text-base font-semibold text-slate-900 dark:text-slate-100">Ainda não há apuração da LRF</p>
            <p class="mt-1 max-w-xs text-sm text-slate-600 dark:text-slate-400">Assim que a primeira apuração do município for lançada, o limite e a folga aparecem aqui.</p>
          </div>

          <div v-else-if="erroLrf" class="mt-6 border border-slate-300 p-6 text-center dark:border-slate-700">
            <p class="text-sm text-slate-700 dark:text-slate-300">Não foi possível carregar o indicador da LRF.</p>
            <button type="button" class="mt-2 min-h-11 rounded-lg px-4 text-sm font-semibold text-primary underline" @click="carregar()">
              Tentar novamente
            </button>
          </div>

          <template v-else-if="lrf">
            <div class="mt-4">
              <LrfGauge
                :percentual="lrf.percentualPessoal"
                :limite="lrf.limitePct"
                :alerta-pct="lrf.alertaPct"
                :prudencial-pct="lrf.prudencialPct"
              />
            </div>

            <div v-if="projecao?.pessoal" class="mt-4 border border-l-4 p-4" :class="CAIXA_RISCO[projecao.pessoal.risco]" role="status">
              <p class="flex flex-wrap items-center gap-2">
                <span class="badge" :class="BADGE_RISCO[projecao.pessoal.risco]">{{ ROTULO_RISCO[projecao.pessoal.risco] }}</span>
                <span class="text-sm font-semibold text-slate-900 dark:text-slate-100">{{ seloPessoal(projecao.pessoal) }}</span>
              </p>
              <p class="mt-2 text-sm text-slate-800 dark:text-slate-200">{{ projecao.pessoal.mensagem }}</p>
              <p v-if="projecao.pessoal.tendenciaPpMes !== null" class="mt-1.5 text-xs text-slate-600 dark:text-slate-400">
                Tendência de {{ sinalTendencia(projecao.pessoal.tendenciaPpMes) }} p.p. ao mês nas últimas {{ projecao.pessoal.mesesAnalisados }} apurações<template v-if="projecao.pessoal.percentualEm6Meses !== null">; em 6 meses: {{ formatarPercentual(projecao.pessoal.percentualEm6Meses) }}</template>.
              </p>
            </div>

            <dl class="mt-6 grid gap-3 sm:grid-cols-2">
              <div class="rounded-lg border border-slate-200/80 bg-slate-50 p-4 dark:border-slate-800/80 dark:bg-slate-950/50">
                <dt class="text-[11px] font-medium uppercase tracking-wider text-slate-500 dark:text-slate-400">Limite legal</dt>
                <dd class="mt-2 text-3xl font-semibold tracking-tight tabular-nums text-slate-900 dark:text-slate-100"><NumeroAnimado :valor="lrf.limitePct" :formato="(n) => formatarPercentual(n)" /></dd>
              </div>
              <div class="rounded-lg border border-slate-200/80 bg-slate-50 p-4 dark:border-slate-800/80 dark:bg-slate-950/50">
                <dt class="text-[11px] font-medium uppercase tracking-wider text-slate-500 dark:text-slate-400">Despesa em 12 meses</dt>
                <dd class="mt-2 text-3xl font-semibold tracking-tight tabular-nums text-slate-900 dark:text-slate-100"><NumeroAnimado :valor="lrf.despesaPessoal12m" :formato="(n) => formatarMoedaCompacta(n)" /></dd>
                <Sparkline v-if="historicoLrf.length > 1" class="mt-3" :valores="historicoLrf.map((p) => p.percentualPessoal ?? NaN)" :referencia="lrf.limitePct" rotulo="Despesa com pessoal sobre a RCL nos últimos meses; linha pontilhada no limite legal" />
              </div>
              <div
                v-if="folgaReais !== null"
                class="rounded-lg border border-l-4 p-4 sm:col-span-2"
                :class="folgaReais < 0 ? 'border-slate-300 border-l-red-700 dark:border-slate-700 dark:border-l-red-500' : 'border-slate-300 border-l-slate-500 dark:border-slate-700'"
              >
                <dt
                  class="text-xs font-medium uppercase tracking-wide"
                  :class="folgaReais < 0 ? 'text-red-800 dark:text-red-300' : 'text-slate-500 dark:text-slate-400'"
                >
                  {{ folgaReais < 0 ? 'Acima do limite em' : 'Folga até o limite' }}
                </dt>
                <dd
                  class="mt-2 text-3xl font-semibold tracking-tight tabular-nums"
                  :class="folgaReais < 0 ? 'text-red-950 dark:text-red-100' : 'text-slate-900 dark:text-slate-100'"
                >
                  {{ formatarMoeda(Math.abs(folgaReais)) }}
                </dd>
              </div>
            </dl>
          </template>
        </section>

        <!-- ============ risco + atalhos ============ -->
        <div class="space-y-6 lg:col-span-2">
          <RiscoParalisacao
            :risco="resumo?.riscoParalisacao ?? null"
            :carregando="carregando"
            :erro="erroResumo"
            @abrir="abrirFaixa"
            @tentar-novamente="carregar()"
          />

          <RouterLink
            v-if="auth.temAlgumPapel('ADMIN_LOCAL', 'MASTER')"
            :to="{ name: 'acessos' }"
            class="vidro group flex min-h-16 items-center justify-between gap-3 p-5 transition hover:bg-white dark:hover:bg-slate-700"
          >
            <span class="flex items-center gap-4">
              <span class="flex h-10 w-10 items-center justify-center border border-slate-300 text-primary dark:border-slate-600">
                <svg class="h-5 w-5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                  <circle cx="9" cy="8" r="3.5" />
                  <path d="M2.5 20c.6-3.6 3.2-5.5 6.5-5.5s5.9 1.9 6.5 5.5M17 11l1.8 1.8L22 9.5" />
                </svg>
              </span>
              <span>
                <span class="block text-sm font-semibold text-slate-900 dark:text-slate-100">Gestão de acessos</span>
                <span class="block text-sm text-slate-600 dark:text-slate-400">Usuários e perfis do município</span>
              </span>
            </span>
            <svg class="h-5 w-5 text-slate-500 transition group-hover:translate-x-0.5 dark:text-slate-400" viewBox="0 0 20 20" fill="currentColor" aria-hidden="true">
              <path fill-rule="evenodd" d="M7.3 15.7a1 1 0 0 1 0-1.4L11.6 10 7.3 5.7a1 1 0 0 1 1.4-1.4l5 5a1 1 0 0 1 0 1.4l-5 5a1 1 0 0 1-1.4 0Z" clip-rule="evenodd" />
            </svg>
          </RouterLink>
        </div>
      </div>

      <!-- ============ minimos constitucionais: quanto falta ate dezembro ============ -->
      <section v-if="minimos.length" aria-labelledby="titulo-minimos" class="cartao entrada mt-6" style="--d: 2">
        <p class="rotulo-secao">Mínimos constitucionais</p>
        <h2 id="titulo-minimos" class="mt-2 titulo-secao">Ensino e saúde até dezembro</h2>
        <div class="mt-4 grid gap-4 md:grid-cols-2">
          <article v-for="m in minimos" :key="m.area" class="border border-l-4 p-4" :class="CAIXA_RISCO[m.risco]">
            <div class="flex flex-wrap items-start justify-between gap-2">
              <div>
                <h3 class="text-base font-semibold text-slate-900 dark:text-slate-100">{{ m.area }}</h3>
                <p class="text-xs text-slate-600 dark:text-slate-400">{{ m.fundamento }}</p>
              </div>
              <span class="badge" :class="BADGE_RISCO[m.risco]">{{ seloMinimo(m) }}</span>
            </div>
            <div
              class="relative mt-4 h-2 bg-slate-200 dark:bg-slate-700"
              role="img"
              :aria-label="`${m.area}: ${formatarPercentual(m.aplicadoPct)} aplicados para um mínimo de ${formatarPercentual(m.minimoPct)}`"
            >
              <div class="h-full" :class="m.situacao === 'A_CUMPRIR' ? 'bg-orange-600' : 'bg-slate-700 dark:bg-slate-300'" :style="{ width: posicoesDaBarra(m.minimoPct, m.aplicadoPct).aplicado + '%' }" />
              <div class="absolute -top-1 h-5 w-0.5 bg-slate-900 dark:bg-slate-100" :style="{ left: posicoesDaBarra(m.minimoPct, m.aplicadoPct).minimo + '%' }" aria-hidden="true" />
            </div>
            <p class="mt-1.5 flex justify-between text-xs tabular-nums text-slate-600 dark:text-slate-400">
              <span>Aplicado {{ formatarPercentual(m.aplicadoPct) }}</span><span>Mínimo {{ formatarPercentual(m.minimoPct) }}</span>
            </p>
            <p class="mt-3 text-sm text-slate-800 dark:text-slate-200">{{ m.mensagem }}</p>
          </article>
        </div>
        <p v-if="projecao?.baseEstimada" class="mt-3 text-xs text-slate-600 dark:text-slate-400">
          Os valores em reais são estimados sobre a soma das previsões anuais de receita carregadas no SIG; não substituem o cálculo da base legal.
        </p>
      </section>

      <!-- ============ visao operacional: processos travados (Anti-Gaveta) e volume de despachos ============ -->
      <div class="mt-6 grid gap-6 lg:grid-cols-2">
        <CartaoAntiGaveta
          :dados="antiGaveta"
          :resumo="antiGavetaResumo"
          :carregando="carregando"
          :erro="erroAntiGaveta"
        />

        <CartaoVolumeDespachos
          :volume="resumo?.volumeDespachosMes ?? null"
          :carregando="carregando"
          :erro="erroResumo"
        />
      </div>
    </main>
  </div>
</template>
