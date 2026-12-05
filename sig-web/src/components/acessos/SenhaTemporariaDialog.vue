<script setup lang="ts">
import { ref, watch } from 'vue'
import ModalBase from '@/components/ui/ModalBase.vue'

/**
 * Mostra a senha provisoria UMA vez (o servidor so guarda o hash). Por isso o dialogo e "persistente":
 * nao fecha com Esc nem clicando fora, e o botao so habilita depois de a pessoa confirmar que anotou.
 */
const props = defineProps<{
  aberto: boolean
  nome: string
  email: string
  senha: string
  contexto: 'criado' | 'redefinida'
}>()

const emit = defineEmits<{ concluir: [] }>()

const copiado = ref(false)
const anotei = ref(false)
let temporizador: ReturnType<typeof setTimeout> | undefined

watch(
  () => props.aberto,
  (abriu) => {
    if (abriu) {
      copiado.value = false
      anotei.value = false
    }
  },
)

async function copiar() {
  try {
    await navigator.clipboard.writeText(props.senha)
  } catch {
    // ambiente sem Clipboard API (http, navegador antigo): seleciona o texto para copiar na mao
    const alvo = document.getElementById('senha-temporaria')
    if (alvo) {
      const faixa = document.createRange()
      faixa.selectNodeContents(alvo)
      const selecao = window.getSelection()
      selecao?.removeAllRanges()
      selecao?.addRange(faixa)
    }
    return
  }
  copiado.value = true
  anotei.value = true
  clearTimeout(temporizador)
  temporizador = setTimeout(() => (copiado.value = false), 2200)
}
</script>

<template>
  <ModalBase :aberto="aberto" titulo-id="titulo-senha-temp" persistente largura="max-w-lg">
    <div class="flex items-start gap-4">
      <span class="flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl bg-emerald-50 dark:bg-emerald-500/10 text-emerald-600 dark:text-emerald-400 ring-1 ring-inset ring-emerald-200 dark:ring-emerald-500/30">
        <svg class="h-6 w-6" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path d="M20 6 9 17l-5-5" />
        </svg>
      </span>
      <div class="min-w-0">
        <h2 id="titulo-senha-temp" class="titulo-secao">
          {{ contexto === 'criado' ? 'Usuário criado' : 'Senha redefinida' }}
        </h2>
        <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">
          Entregue esta senha provisória a <strong class="font-semibold text-slate-800 dark:text-slate-200">{{ nome }}</strong>
          (<span class="break-all">{{ email }}</span>). Ela deverá trocá-la no primeiro acesso.
        </p>
      </div>
    </div>

    <div class="mt-5 rounded-2xl bg-slate-950 p-1 shadow-inner">
      <div class="flex items-center justify-between gap-3 rounded-[0.9rem] bg-slate-900 px-4 py-4">
        <code
          id="senha-temporaria"
          class="select-all break-all font-mono text-xl font-semibold tracking-[0.18em] text-emerald-300"
          data-autofocus
          tabindex="0"
        >{{ senha }}</code>
        <button
          type="button"
          class="inline-flex min-h-10 shrink-0 items-center gap-1.5 rounded-lg bg-white/10 px-3 text-sm font-medium text-white transition hover:bg-white/20 active:scale-95"
          @click="copiar"
        >
          <svg v-if="!copiado" class="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <rect x="9" y="9" width="11" height="11" rx="2" />
            <path d="M5 15V6a2 2 0 0 1 2-2h9" />
          </svg>
          <svg v-else class="h-4 w-4 text-emerald-300" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path d="M20 6 9 17l-5-5" />
          </svg>
          <span aria-live="polite">{{ copiado ? 'Copiada' : 'Copiar' }}</span>
        </button>
      </div>
    </div>

    <p class="mt-3 flex items-start gap-2 text-sm text-amber-800 dark:text-amber-300">
      <svg class="mt-0.5 h-4 w-4 shrink-0" viewBox="0 0 20 20" fill="currentColor" aria-hidden="true">
        <path fill-rule="evenodd" d="M8.5 2.5c.7-1.2 2.3-1.2 3 0l6.3 10.9c.7 1.2-.2 2.6-1.5 2.6H3.7c-1.3 0-2.2-1.4-1.5-2.6L8.5 2.5ZM10 6a.75.75 0 0 1 .75.75v3.5a.75.75 0 0 1-1.5 0v-3.5A.75.75 0 0 1 10 6Zm0 8a1 1 0 1 0 0-2 1 1 0 0 0 0 2Z" clip-rule="evenodd" />
      </svg>
      Esta senha não será exibida novamente. Se for perdida, será preciso redefini-la.
    </p>

    <label class="mt-5 flex min-h-11 cursor-pointer items-center gap-3 text-sm text-slate-700 dark:text-slate-300">
      <input v-model="anotei" type="checkbox" class="h-5 w-5 rounded-md border-slate-300 dark:border-slate-600 text-primary focus:ring-primary" />
      Já copiei ou anotei a senha em local seguro
    </label>

    <button
      type="button"
      class="mt-5 min-h-12 w-full rounded-xl bg-gradient-to-b from-primary to-primary-dark px-5 text-sm font-semibold text-primary-contrast shadow-md shadow-primary/25 transition hover:brightness-110 active:scale-[0.99] disabled:cursor-not-allowed disabled:opacity-40"
      :disabled="!anotei"
      @click="emit('concluir')"
    >
      Concluir
    </button>
  </ModalBase>
</template>
