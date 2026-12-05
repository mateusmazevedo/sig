<script setup lang="ts">
import type { EChartsOption } from 'echarts'
import { LineChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TooltipComponent } from 'echarts/components'
import { use } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { computed } from 'vue'
import VChart from 'vue-echarts'
import { useModoCor } from '@/composables/useModoCor'
import { formatarMoeda, formatarMoedaCompacta } from '@/utils/format'

use([LineChart, GridComponent, TooltipComponent, LegendComponent, CanvasRenderer])

const props = defineProps<{ serie: { mes: number; base: number; cenario: number }[]; mesDeRuptura: number | null }>()
const { escuro } = useModoCor()

const option = computed<EChartsOption>(() => {
  const texto = escuro.value ? '#cbd5e1' : '#475569'
  const grade = escuro.value ? '#334155' : '#e2e8f0'
  return {
    animation: false,
    grid: { left: 70, right: 16, top: 36, bottom: 28 },
    legend: { top: 0, textStyle: { color: texto } },
    tooltip: {
      trigger: 'axis',
      valueFormatter: (v) => formatarMoeda(Number(v)),
    },
    xAxis: { type: 'category', data: props.serie.map((p) => `Mês ${p.mes}`), axisLabel: { color: texto }, axisLine: { lineStyle: { color: grade } } },
    yAxis: {
      type: 'value',
      axisLabel: { color: texto, formatter: (v: number) => formatarMoedaCompacta(v) },
      splitLine: { lineStyle: { color: grade } },
    },
    series: [
      { name: 'Sem mudança', type: 'line', data: props.serie.map((p) => p.base), showSymbol: false, lineStyle: { type: 'dashed', color: '#64748b' }, itemStyle: { color: '#64748b' } },
      {
        name: 'Cenário',
        type: 'line',
        data: props.serie.map((p) => p.cenario),
        showSymbol: false,
        lineStyle: { width: 3, color: props.mesDeRuptura ? '#dc2626' : '#2563eb' },
        itemStyle: { color: props.mesDeRuptura ? '#dc2626' : '#2563eb' },
        markLine: { silent: true, symbol: 'none', label: { show: false }, lineStyle: { color: '#dc2626', type: 'dotted' }, data: [{ yAxis: 0 }] },
      },
    ],
  }
})

const descricao = computed(() =>
  props.mesDeRuptura
    ? `Projeção do caixa: no cenário, a disponibilidade fica negativa no mês ${props.mesDeRuptura}.`
    : 'Projeção do caixa: no cenário, a disponibilidade se mantém positiva no horizonte.',
)
</script>

<template>
  <div class="h-64 w-full" role="img" :aria-label="descricao">
    <VChart :option="option" autoresize class="h-full w-full" />
  </div>
</template>
