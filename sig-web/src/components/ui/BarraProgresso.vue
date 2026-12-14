<script setup lang="ts">
/**
 * Mini-barra CSS para a propria celula da tabela (bullet chart simples). `valor` e a fracao 0..1; acima de 1 enche
 * e marca a barra como estourada. O tom segue o alerta: neutro (slate), alerta (ambar) ou critico (vermelho).
 */
import { computed, onMounted, ref } from 'vue'

const props = withDefaults(defineProps<{ valor: number | null; tom?: 'neutro' | 'alerta' | 'critico'; rotulo: string }>(), { tom: 'neutro' })

const percentual = computed(() => (props.valor == null || !Number.isFinite(props.valor) ? null : Math.max(0, Math.min(1, props.valor))))
/** A barra nasce vazia e enche ao montar: o preenchimento e visivel, nao um salto. */
const montado = ref(false)
onMounted(() => requestAnimationFrame(() => (montado.value = true)))

const cor = computed(() => ({
  neutro: 'bg-slate-600 dark:bg-slate-300',
  alerta: 'bg-amber-600 dark:bg-amber-400',
  critico: 'bg-red-700 dark:bg-red-500',
})[props.tom])
</script>

<template>
  <div class="inline-flex items-center gap-2 align-middle" :title="percentual == null ? rotulo : `${rotulo}: ${Math.round(percentual * 100)}%`">
    <div class="h-1.5 w-20 overflow-hidden bg-slate-200 dark:bg-slate-700" role="img" :aria-label="percentual == null ? `${rotulo}: sem dados` : `${rotulo}: ${Math.round(percentual * 100)}%`">
      <div v-if="percentual != null" class="h-full transition-[width] duration-500" :class="cor" :style="{ width: montado ? `${percentual * 100}%` : '0%' }" />
    </div>
    <span v-if="percentual != null" class="w-10 text-right text-xs tabular-nums text-slate-600 dark:text-slate-400">{{ Math.round(percentual * 100) }}%</span>
  </div>
</template>
