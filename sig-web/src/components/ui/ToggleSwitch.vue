<script setup lang="ts">
/** Interruptor animado verde/cinza. Acessivel (role="switch"), com estado de carregamento no proprio botao. */
defineProps<{
  modelValue: boolean
  /** Nome acessivel, ex.: "Acesso de Maria Souza". */
  label: string
  disabled?: boolean
  loading?: boolean
}>()

const emit = defineEmits<{ 'update:modelValue': [valor: boolean] }>()
</script>

<template>
  <button
    type="button"
    role="switch"
    :aria-checked="modelValue"
    :aria-label="label"
    :aria-busy="loading"
    :disabled="disabled || loading"
    class="relative inline-flex h-7 w-12 shrink-0 cursor-pointer items-center rounded-full shadow-inner transition-colors duration-300 ease-out focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-600 disabled:cursor-not-allowed disabled:opacity-50"
    :class="modelValue ? 'bg-emerald-500' : 'bg-slate-300 dark:bg-slate-600'"
    @click="emit('update:modelValue', !modelValue)"
  >
    <span
      class="pointer-events-none inline-flex h-5 w-5 transform items-center justify-center rounded-full bg-white shadow-md ring-1 ring-black/5 transition-transform duration-300 ease-[cubic-bezier(0.34,1.56,0.64,1)]"
      :class="modelValue ? 'translate-x-6' : 'translate-x-1'"
    >
      <svg v-if="loading" class="h-3 w-3 animate-spin text-slate-500" viewBox="0 0 24 24" fill="none" aria-hidden="true">
        <circle cx="12" cy="12" r="9" stroke="currentColor" stroke-width="3" opacity="0.25" />
        <path d="M21 12a9 9 0 0 0-9-9" stroke="currentColor" stroke-width="3" stroke-linecap="round" />
      </svg>
    </span>
  </button>
</template>
