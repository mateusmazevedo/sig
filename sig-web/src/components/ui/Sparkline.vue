<script setup lang="ts">
import { computed } from 'vue'

/**
 * Mini-grafico de tendencia (SVG, sem biblioteca). Opcional: linha pontilhada de referencia (ex.: limite legal da LRF).
 * Sem dados suficientes, nao desenha nada.
 */
const props = withDefaults(defineProps<{ valores: number[]; referencia?: number; altura?: number; rotulo: string }>(), { altura: 44 })

const LARGURA = 160
const geometria = computed(() => {
  const v = props.valores.filter((n) => Number.isFinite(n))
  if (v.length < 2) return null
  const todos = props.referencia != null ? [...v, props.referencia] : v
  const min = Math.min(...todos)
  const max = Math.max(...todos)
  const amplitude = max - min || 1
  const y = (n: number) => props.altura - 4 - ((n - min) / amplitude) * (props.altura - 8)
  const passo = LARGURA / (v.length - 1)
  const pontos = v.map((n, i) => [i * passo, y(n)] as const)
  return {
    linha: pontos.map(([x, yy]) => `${x.toFixed(1)},${yy.toFixed(1)}`).join(' '),
    ultimo: pontos[pontos.length - 1],
    yRef: props.referencia != null ? y(props.referencia) : null,
  }
})
</script>

<template>
  <svg v-if="geometria" :viewBox="`0 0 ${LARGURA} ${altura}`" class="h-11 w-full overflow-visible" role="img" :aria-label="rotulo" preserveAspectRatio="none">
    <line v-if="geometria.yRef != null" x1="0" :x2="LARGURA" :y1="geometria.yRef" :y2="geometria.yRef"
          class="stroke-red-700 dark:stroke-red-400" stroke-width="1" stroke-dasharray="3 3" vector-effect="non-scaling-stroke" />
    <polyline :points="geometria.linha" fill="none" class="stroke-slate-700 dark:stroke-slate-300" stroke-width="1.5" stroke-linejoin="round" vector-effect="non-scaling-stroke" />
    <circle :cx="geometria.ultimo[0]" :cy="geometria.ultimo[1]" r="2.5" class="fill-slate-900 dark:fill-slate-100" />
  </svg>
</template>
