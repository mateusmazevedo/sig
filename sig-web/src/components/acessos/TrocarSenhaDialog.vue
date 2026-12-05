<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import ModalBase from '@/components/ui/ModalBase.vue'
import { ApiError } from '@/services/api'
import { alterarPropriaSenha } from '@/services/usuariosService'

/** Troca da PROPRIA senha (exige a atual). Quem entrou com senha provisoria precisa passar por aqui. */
const props = defineProps<{ aberto: boolean; obrigatoria?: boolean }>()
const emit = defineEmits<{ fechar: []; alterada: [] }>()

const form = reactive({ atual: '', nova: '', confirmar: '' })
const mostrar = ref(false)
const enviando = ref(false)
const erroAtual = ref('')
const erroNova = ref('')
const erroGeral = ref('')

watch(
  () => props.aberto,
  (abriu) => {
    if (!abriu) return
    Object.assign(form, { atual: '', nova: '', confirmar: '' })
    mostrar.value = false
    erroAtual.value = erroNova.value = erroGeral.value = ''
  },
)

// mesmas regras do backend (PoliticaSenha): 8+ caracteres, letras e numeros
const forca = computed(() => {
  const s = form.nova
  const regras = [s.length >= 8, /[A-Za-z]/.test(s) && /\d/.test(s), s.length >= 12 || /[^A-Za-z0-9]/.test(s)]
  return regras.filter(Boolean).length
})
const confere = computed(() => form.nova !== '' && form.nova === form.confirmar)
const pode = computed(() => form.atual !== '' && forca.value >= 2 && confere.value && !enviando.value)

async function enviar() {
  if (!pode.value) return
  enviando.value = true
  erroAtual.value = erroNova.value = erroGeral.value = ''
  try {
    await alterarPropriaSenha({ senhaAtual: form.atual, novaSenha: form.nova })
    emit('alterada')
  } catch (e) {
    if (e instanceof ApiError && e.problem.codigo === 'SENHA_ATUAL_INCORRETA') erroAtual.value = e.message
    else if (e instanceof ApiError && (e.problem.codigo === 'SENHA_FRACA' || e.problem.codigo === 'SENHA_REPETIDA')) erroNova.value = e.message
    else erroGeral.value = e instanceof ApiError && e.status !== 0 ? e.message : 'Não foi possível alterar a senha. Verifique sua conexão.'
  } finally {
    enviando.value = false
  }
}

const campo =
  'mt-1.5 block min-h-12 w-full rounded-xl border-0 bg-white dark:bg-slate-800/70 px-3.5 text-base text-slate-900 dark:text-slate-100 shadow-sm ring-1 ring-inset focus:ring-2 focus:ring-inset focus:ring-primary'
const tipo = computed(() => (mostrar.value ? 'text' : 'password'))
</script>

<template>
  <ModalBase :aberto="aberto" titulo-id="titulo-trocar-senha" :persistente="enviando || obrigatoria" @fechar="emit('fechar')">
    <h2 id="titulo-trocar-senha" class="titulo-secao">Alterar minha senha</h2>
    <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">
      <template v-if="obrigatoria">Sua senha é provisória. Defina uma senha só sua para continuar usando o sistema com segurança.</template>
      <template v-else>Depois da troca você entrará novamente com a nova senha.</template>
    </p>

    <form class="mt-5 space-y-4" novalidate @submit.prevent="enviar">
      <div>
        <label for="ts-atual" class="block text-sm font-medium text-slate-800 dark:text-slate-200">Senha atual</label>
        <input id="ts-atual" v-model="form.atual" data-autofocus :type="tipo" autocomplete="current-password" :class="[campo, erroAtual ? 'ring-red-400' : 'ring-slate-200 dark:ring-slate-700']" />
        <p class="mt-1 min-h-5 text-sm text-red-600 dark:text-red-400" role="alert">{{ erroAtual }}</p>
      </div>

      <div>
        <label for="ts-nova" class="block text-sm font-medium text-slate-800 dark:text-slate-200">Nova senha</label>
        <input id="ts-nova" v-model="form.nova" :type="tipo" autocomplete="new-password" :class="[campo, erroNova ? 'ring-red-400' : 'ring-slate-200 dark:ring-slate-700']" />
        <div class="mt-2 flex gap-1.5" aria-hidden="true">
          <span v-for="n in 3" :key="n" class="h-1.5 flex-1 rounded-full transition-colors duration-300"
            :class="n <= forca ? (forca === 1 ? 'bg-red-400' : forca === 2 ? 'bg-amber-400' : 'bg-emerald-500') : 'bg-slate-200 dark:bg-slate-700'" />
        </div>
        <p class="mt-1 min-h-5 text-sm" :class="erroNova ? 'text-red-600 dark:text-red-400' : 'text-slate-500 dark:text-slate-400'" role="alert">
          {{ erroNova || 'Mínimo de 8 caracteres, combinando letras e números.' }}
        </p>
      </div>

      <div>
        <label for="ts-conf" class="block text-sm font-medium text-slate-800 dark:text-slate-200">Confirmar nova senha</label>
        <input id="ts-conf" v-model="form.confirmar" :type="tipo" autocomplete="new-password" :class="[campo, form.confirmar && !confere ? 'ring-red-400' : 'ring-slate-200 dark:ring-slate-700']" />
        <p class="mt-1 min-h-5 text-sm text-red-600 dark:text-red-400">{{ form.confirmar && !confere ? 'As senhas não coincidem.' : '' }}</p>
      </div>

      <label class="flex min-h-11 cursor-pointer items-center gap-3 text-sm text-slate-700 dark:text-slate-300">
        <input v-model="mostrar" type="checkbox" class="h-5 w-5 rounded-md border-slate-300 dark:border-slate-600 text-primary focus:ring-primary" />
        Mostrar senhas
      </label>

      <p v-if="erroGeral" class="rounded-xl bg-red-50 dark:bg-red-500/10 p-3 text-sm text-red-900 dark:text-red-200 ring-1 ring-inset ring-red-200 dark:ring-red-500/30" role="alert">{{ erroGeral }}</p>

      <div class="flex flex-col-reverse gap-3 pt-1 sm:flex-row sm:justify-end">
        <button v-if="!obrigatoria" type="button" class="min-h-12 rounded-xl px-5 text-sm font-semibold text-slate-700 dark:text-slate-300 transition hover:bg-slate-900/5 dark:hover:bg-white/10 disabled:opacity-50" :disabled="enviando" @click="emit('fechar')">
          Cancelar
        </button>
        <button type="submit" class="inline-flex min-h-12 items-center justify-center rounded-xl bg-gradient-to-b from-primary to-primary-dark px-5 text-sm font-semibold text-primary-contrast shadow-md shadow-primary/25 transition hover:brightness-110 active:scale-[0.98] disabled:opacity-50" :disabled="!pode">
          {{ enviando ? 'Salvando…' : 'Alterar senha' }}
        </button>
      </div>
    </form>
  </ModalBase>
</template>
