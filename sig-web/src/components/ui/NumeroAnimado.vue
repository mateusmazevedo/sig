<script setup lang="ts">
import { computed } from 'vue'
import { useContador } from '@/composables/useContador'

/** Numero que conta ate o valor (e reaparece animado quando o valor muda). Formato opcional, pt-BR por padrao. */
const props = withDefaults(defineProps<{ valor: number | null | undefined; formato?: (n: number) => string }>(), {
  formato: (n: number) => new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 0 }).format(n),
})

const animado = useContador(() => props.valor)
const texto = computed(() => (props.valor == null ? '—' : props.formato(animado.value)))
</script>

<template>
  <span class="tabular-nums">{{ texto }}</span>
</template>
