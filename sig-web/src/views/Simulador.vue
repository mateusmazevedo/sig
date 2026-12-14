<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import CabecalhoModulo from '@/components/fiscal/CabecalhoModulo.vue'
import CaixaProjetadaChart from '@/components/fiscal/CaixaProjetadaChart.vue'
import IndicadorFiscal from '@/components/fiscal/IndicadorFiscal.vue'
import LrfGauge from '@/components/LrfGauge.vue'
import { listarCenarios, salvarCenario, simular } from '@/services/simuladorService'
import type { CenarioSalvo, PremissasSimulador, SimuladorResultado } from '@/types/api'
import { formatarMoeda, formatarMoedaCompacta, formatarPercentual } from '@/utils/format'
import { CENARIOS_PRONTOS, normalizarPremissas, PREMISSAS_ZERADAS, ROTULO_VEREDITO, temPremissa } from '@/utils/simulador'

const premissas = ref<PremissasSimulador>({ ...PREMISSAS_ZERADAS })
const resultado = ref<SimuladorResultado | null>(null)
const calculando = ref(true)
const falhou = ref(false)
const semDados = ref(false)
const cenarios = ref<CenarioSalvo[]>([])
const nome = ref('')
const aviso = ref('')

let timer: ReturnType<typeof setTimeout> | undefined
let controle: AbortController | undefined

/** Recalcula em memoria no servidor; pedidos antigos sao cancelados para a tela nunca mostrar um resultado velho. */
async function recalcular() {
  controle?.abort()
  controle = new AbortController()
  calculando.value = true
  try {
    resultado.value = await simular(normalizarPremissas(premissas.value), controle.signal)
    falhou.value = false
    semDados.value = false
  } catch (e) {
    if ((e as { code?: string }).code === 'ERR_CANCELED') return
    if ((e as { status?: number }).status === 404) semDados.value = true
    else falhou.value = true
  } finally {
    calculando.value = false
  }
}

watch(premissas, () => {
  clearTimeout(timer)
  timer = setTimeout(recalcular, 250)
}, { deep: true })

onMounted(async () => {
  void recalcular()
  cenarios.value = await listarCenarios().catch(() => [])
})
onBeforeUnmount(() => {
  clearTimeout(timer)
  controle?.abort()
})

function aplicar(p: Partial<PremissasSimulador>) {
  premissas.value = { ...PREMISSAS_ZERADAS, ...p }
}

async function salvar() {
  aviso.value = ''
  try {
    const c = await salvarCenario(nome.value.trim(), normalizarPremissas(premissas.value))
    cenarios.value = [c, ...cenarios.value].slice(0, 20)
    nome.value = ''
  } catch {
    aviso.value = 'Não foi possível salvar o cenário.'
  }
}

const p = computed(() => resultado.value?.pessoal ?? null)
const estoura = computed(() => p.value?.nivelCenario === 'EXCEDIDO')
const veredito = computed(() => (resultado.value ? ROTULO_VEREDITO[resultado.value.veredito] : null))
const comMudanca = computed(() => temPremissa(premissas.value))
</script>

<template>
  <div class="relative min-h-dvh overflow-x-clip">
    <main class="relative w-full px-4 pb-12 pt-4 sm:px-6">
      <CabecalhoModulo
        rotulo="Inovação"
        titulo="Simulador de cenários"
        descricao="Teste um reajuste, novas contratações ou uma queda de arrecadação e veja na hora o efeito na LRF, nos mínimos constitucionais e no caixa. É só uma simulação: nada do município é alterado."
        :competencia="resultado?.competenciaLrf"
      />

      <section v-if="semDados" class="cartao mt-6">
        <h2 class="titulo-secao">Sem apuração da LRF</h2>
        <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">Carregue a apuração da LRF do município para poder simular cenários.</p>
      </section>
      <section v-else-if="falhou && !resultado" class="cartao mt-6" role="alert">
        <h2 class="titulo-secao">Não foi possível simular</h2>
        <button type="button" class="botao-primario mt-3" @click="recalcular">Tentar novamente</button>
      </section>

      <div v-else class="mt-6 grid grid-cols-[minmax(0,1fr)] gap-6 lg:grid-cols-[22rem_minmax(0,1fr)]">
        <!-- premissas -->
        <section class="cartao h-fit" aria-labelledby="t-premissas">
          <h2 id="t-premissas" class="titulo-secao">Premissas</h2>
          <div class="mt-3 flex flex-wrap gap-2">
            <button v-for="c in CENARIOS_PRONTOS" :key="c.nome" type="button" class="botao-vidro !min-h-9 !px-3 text-xs" @click="aplicar(c.premissas)">{{ c.nome }}</button>
            <button type="button" class="botao-vidro !min-h-9 !px-3 text-xs" @click="aplicar({})">Zerar</button>
          </div>

          <div class="mt-4 grid gap-5">
            <label class="grid gap-1 text-sm font-medium">Reajuste salarial: {{ formatarPercentual(premissas.reajusteSalarialPct) }}
              <input v-model.number="premissas.reajusteSalarialPct" type="range" min="-10" max="30" step="0.5" aria-label="Reajuste salarial em %" />
            </label>
            <label class="grid gap-1 text-sm font-medium">Novos servidores
              <input v-model.number="premissas.novosServidores" type="number" min="0" max="100000" class="campo border border-slate-300 dark:border-slate-700" />
            </label>
            <label class="grid gap-1 text-sm font-medium">Salário médio dos novos (R$)
              <input v-model.number="premissas.salarioMedioNovos" type="number" min="0" step="100" class="campo border border-slate-300 dark:border-slate-700" />
            </label>
            <label class="grid gap-1 text-sm font-medium">Queda na arrecadação: {{ formatarPercentual(premissas.quedaArrecadacaoPct) }}
              <input v-model.number="premissas.quedaArrecadacaoPct" type="range" min="0" max="40" step="0.5" aria-label="Queda na arrecadação em %" />
            </label>
            <label class="grid gap-1 text-sm font-medium">Meses de efeito no ano: {{ premissas.mesesDeEfeito }}
              <input v-model.number="premissas.mesesDeEfeito" type="range" min="1" max="12" step="1" aria-label="Meses de efeito" />
            </label>
          </div>

          <form class="mt-6 flex gap-2" @submit.prevent="salvar">
            <input v-model="nome" class="campo min-w-0 flex-1 border border-slate-300 dark:border-slate-700" placeholder="Nome para guardar" maxlength="120" required aria-label="Nome do cenário" />
            <button type="submit" class="botao-vidro" :disabled="!nome.trim()">Guardar</button>
          </form>
          <p v-if="aviso" class="mt-2 text-sm text-red-700 dark:text-red-300" role="alert">{{ aviso }}</p>
          <ul v-if="cenarios.length" class="mt-4 grid gap-2 text-sm">
            <li v-for="c in cenarios" :key="c.id">
              <button type="button" class="w-full rounded-lg px-2 py-1.5 text-left hover:bg-slate-900/5 dark:hover:bg-white/10" @click="aplicar(c.premissas)">
                <span class="font-medium">{{ c.nome }}</span>
                <span class="block text-xs text-slate-600 dark:text-slate-400">{{ formatarPercentual(c.resumo.percentualBase) }} → {{ formatarPercentual(c.resumo.percentualCenario) }} da RCL</span>
              </button>
            </li>
          </ul>
        </section>

        <!-- resultado -->
        <div class="grid min-w-0 grid-cols-[minmax(0,1fr)] gap-6" :class="calculando ? 'opacity-70 transition-opacity' : ''" aria-live="polite">
          <template v-if="resultado && p">
            <section v-if="estoura" class="cartao border-2 border-red-500" role="alert">
              <h2 class="titulo-secao text-red-800 dark:text-red-200">Este cenário estoura o limite da LRF</h2>
              <p class="mt-1 text-sm text-slate-800 dark:text-slate-200">{{ p.mensagem }}</p>
            </section>

            <section class="cartao" aria-labelledby="t-termometro">
              <div class="flex flex-wrap items-center justify-between gap-2">
                <h2 id="t-termometro" class="titulo-secao">Termômetro da LRF — despesa de pessoal / RCL</h2>
                <span v-if="veredito" class="badge" :class="veredito.badge">{{ veredito.rotulo }}</span>
              </div>
              <div class="mt-3 grid gap-4 sm:grid-cols-2">
                <div>
                  <p class="text-center text-sm font-semibold text-slate-600 dark:text-slate-400">Hoje</p>
                  <LrfGauge :percentual="p.percentualBase" :limite="p.limitePct" :alerta-pct="(p.alertaPct / p.limitePct) * 100" :prudencial-pct="(p.prudencialPct / p.limitePct) * 100" />
                </div>
                <div>
                  <p class="text-center text-sm font-semibold text-slate-600 dark:text-slate-400">No cenário</p>
                  <LrfGauge :percentual="p.percentualCenario" :limite="p.limitePct" :alerta-pct="(p.alertaPct / p.limitePct) * 100" :prudencial-pct="(p.prudencialPct / p.limitePct) * 100" />
                </div>
              </div>
              <p v-if="!estoura" class="mt-2 text-center text-sm text-slate-700 dark:text-slate-300">{{ p.mensagem }}</p>
            </section>

            <section class="grid min-w-0 grid-cols-[minmax(0,1fr)] gap-4 sm:grid-cols-2 xl:grid-cols-4" aria-label="Números do cenário">
              <IndicadorFiscal rotulo="Variação" :valor="`${p.variacaoPp >= 0 ? '+' : ''}${p.variacaoPp.toFixed(2).replace('.', ',')} p.p.`" :apoio="comMudanca ? 'sobre a RCL' : 'sem premissas'" />
              <IndicadorFiscal rotulo="Folga até o limite" :valor="formatarMoedaCompacta(p.folgaCenario)" :apoio="`hoje: ${formatarMoedaCompacta(p.folgaBase)}`" :tom="p.folgaCenario < 0 ? 'critico' : 'neutro'" />
              <IndicadorFiscal rotulo="Reajuste máximo" :valor="p.reajusteMaximoLegalPct === null ? '—' : formatarPercentual(p.reajusteMaximoLegalPct)" :apoio="p.reajusteMaximoPrudencialPct === null ? 'até o limite legal' : `${formatarPercentual(p.reajusteMaximoPrudencialPct)} antes do prudencial`" />
              <IndicadorFiscal rotulo="Custo adicional" :valor="formatarMoedaCompacta(p.impactoReajuste + p.custoNovosServidores)" apoio="de pessoal no ano" />
            </section>

            <section v-if="resultado.minimos.length" class="cartao !p-0" aria-labelledby="t-minimos">
              <div class="px-5 pt-5"><h2 id="t-minimos" class="titulo-secao">Mínimos constitucionais</h2></div>
              <div class="mt-4 overflow-x-auto">
                <table class="tabela-fiscal">
                  <thead><tr><th>Área</th><th>Mínimo</th><th>Hoje</th><th>No cenário</th><th>Situação</th></tr></thead>
                  <tbody>
                    <tr v-for="m in resultado.minimos" :key="m.area">
                      <td class="font-medium">{{ m.area }}</td>
                      <td>{{ formatarPercentual(m.depois.minimoPct) }}</td>
                      <td>{{ formatarPercentual(m.aplicadoAntesPct) }}</td>
                      <td :class="m.piorou ? 'font-semibold text-red-700 dark:text-red-300' : ''">{{ formatarPercentual(m.aplicadoDepoisPct) }}</td>
                      <td>{{ m.depois.mensagem }}</td>
                    </tr>
                  </tbody>
                </table>
              </div>
              <p v-if="resultado.baseDosMinimosEstimada" class="px-5 pb-4 pt-2 text-xs text-slate-600 dark:text-slate-400">Valores em R$ estimados sobre a soma das previsões anuais de receita.</p>
            </section>

            <section class="cartao" aria-labelledby="t-caixa">
              <div class="flex flex-wrap items-center justify-between gap-2">
                <h2 id="t-caixa" class="titulo-secao">Caixa projetado</h2>
                <span class="badge" :class="ROTULO_VEREDITO[resultado.caixa.risco].badge">{{ resultado.caixa.risco === 'SEGURO' ? 'Sem ruptura' : resultado.caixa.risco === 'CRITICO' ? 'Ruptura' : 'Atenção' }}</span>
              </div>
              <p class="mt-1 text-sm text-slate-700 dark:text-slate-300">{{ resultado.caixa.mensagem }}</p>
              <p class="mt-1 text-xs text-slate-600 dark:text-slate-400">
                Disponibilidade hoje: {{ formatarMoeda(resultado.caixa.disponibilidadeAtual) }} · impacto mensal: {{ formatarMoeda(resultado.caixa.impactoMensal) }}
              </p>
              <CaixaProjetadaChart class="mt-3" :serie="resultado.caixa.serie" :mes-de-ruptura="resultado.caixa.mesDeRuptura" />
            </section>

            <section v-if="resultado.alertas.length" class="cartao" aria-labelledby="t-alertas">
              <h2 id="t-alertas" class="titulo-secao">Alertas</h2>
              <ul class="mt-2 list-disc pl-5 text-sm text-slate-800 dark:text-slate-200"><li v-for="a in resultado.alertas" :key="a">{{ a }}</li></ul>
            </section>

            <details class="cartao text-sm">
              <summary class="cursor-pointer font-semibold">Como o simulador calcula</summary>
              <ul class="mt-2 list-disc pl-5 text-slate-700 dark:text-slate-300"><li v-for="x in resultado.pressupostos" :key="x">{{ x }}</li></ul>
            </details>
          </template>
          <section v-else class="cartao" role="status"><p class="text-sm text-slate-600 dark:text-slate-400">Calculando…</p></section>
        </div>
      </div>
    </main>
  </div>
</template>
