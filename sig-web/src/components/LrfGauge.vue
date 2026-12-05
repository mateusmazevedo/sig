<script setup lang="ts">
import type { EChartsOption } from 'echarts'
import { GaugeChart } from 'echarts/charts'
import { use } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { computed } from 'vue'
import VChart from 'vue-echarts'
import { useModoCor } from '@/composables/useModoCor'
import { classificarLrf, ESTILO_NIVEL, limitesLrf, type NivelLrf } from '@/utils/lrf'
import { formatarPercentual } from '@/utils/format'

// tree-shaking do ECharts: so o que o velocimetro usa entra no bundle
use([GaugeChart, CanvasRenderer])

const props = withDefaults(
  defineProps<{
    /** Despesa de pessoal / RCL, em % (ex.: 51.8). */
    percentual: number
    limite?: number
    /** % DO LIMITE em que o alerta dispara. */
    alertaPct?: number
    /** % DO LIMITE do limite prudencial. */
    prudencialPct?: number
  }>(),
  { limite: 54, alertaPct: 90, prudencialPct: 95 },
)

const limites = computed(() => limitesLrf(props.limite, props.alertaPct, props.prudencialPct))
const nivel = computed(() => classificarLrf(props.percentual, limites.value))
const estilo = computed(() => ESTILO_NIVEL[nivel.value])

// o canvas nao enxerga classes do Tailwind: cores e tracos mudam por JS conforme o modo
const { escuro } = useModoCor()
const corDe = (n: NivelLrf) => (escuro.value ? ESTILO_NIVEL[n].corEscuro : ESTILO_NIVEL[n].cor)
const corAtual = computed(() => corDe(nivel.value))
const corDoRotulo = computed(() => (escuro.value ? '#94a3b8' : '#475569'))
const corDoTraco = computed(() => (escuro.value ? '#475569' : '#94a3b8'))

// escala de 0 ate um multiplo de 10 que sempre comporta o valor (cobre o caso de estouro)
const maximo = computed(() => Math.max(70, Math.ceil((props.percentual + 5) / 10) * 10))

const reduzMovimento =
  typeof window !== 'undefined' && window.matchMedia?.('(prefers-reduced-motion: reduce)').matches

const option = computed<EChartsOption>(() => {
  const { alerta, prudencial, limite } = limites.value
  const max = maximo.value
  return {
    animation: !reduzMovimento,
    series: [
      {
        type: 'gauge',
        min: 0,
        max,
        splitNumber: max / 10,
        startAngle: 200,
        endAngle: -20,
        radius: '96%',
        center: ['50%', '64%'],
        // faixas da escala: verde ate o alerta, amarelo, laranja (prudencial) e vermelho acima do limite
        axisLine: {
          lineStyle: {
            width: 16,
            color: [
              [alerta / max, corDe('ok')],
              [prudencial / max, corDe('alerta')],
              [limite / max, corDe('prudencial')],
              [1, corDe('excedido')],
            ],
          },
        },
        pointer: { width: 6, length: '58%', itemStyle: { color: corAtual.value } },
        anchor: { show: true, size: 14, itemStyle: { color: corAtual.value } },
        axisTick: { show: false },
        splitLine: { length: 8, lineStyle: { color: corDoTraco.value, width: 1 } },
        axisLabel: { distance: 24, color: corDoRotulo.value, fontSize: 11, formatter: (v: number) => `${v}%` },
        title: { show: false },
        detail: {
          valueAnimation: true,
          fontSize: 36,
          fontWeight: 700,
          offsetCenter: [0, '42%'],
          color: corAtual.value,
          formatter: (v: number) => formatarPercentual(v),
        },
        data: [{ value: Math.round(props.percentual * 10) / 10 }],
      },
    ],
  }
})

const descricao = computed(
  () =>
    `Despesa com pessoal em ${formatarPercentual(props.percentual)} da receita corrente líquida. ` +
    `${estilo.value.rotulo}. Limite legal de ${formatarPercentual(props.limite)}.`,
)
</script>

<template>
  <div class="flex flex-col items-center">
    <!-- o grafico e um canvas: o texto equivalente vai no aria-label e no selo abaixo -->
    <div class="h-56 w-full max-w-sm" role="img" :aria-label="descricao">
      <VChart :option="option" autoresize class="h-full w-full" />
    </div>
    <span
      class="-mt-2 inline-flex items-center gap-2 rounded-full px-3 py-1.5 text-sm font-semibold"
      :class="estilo.selo"
    >
      <span class="h-2.5 w-2.5 rounded-full" :style="{ backgroundColor: corAtual }" aria-hidden="true" />
      {{ estilo.rotulo }}
    </span>
  </div>
</template>
