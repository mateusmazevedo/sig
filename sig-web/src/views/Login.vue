<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import MarcaSig from '@/components/brand/MarcaSig.vue'
import { useTheme, type ResultadoTema } from '@/composables/useTheme'
import { ApiError } from '@/services/api'
import { useAuthStore } from '@/stores/authStore'
import { subdominioAtual } from '@/utils/dominio'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const { tema, carregarPorDominio } = useTheme()

// O municipio vem do subdominio da URL (rosario.sig.exemplo.gov.br): a tela se veste com a marca dele
const dominio = subdominioAtual()
const situacao = ref<'carregando' | ResultadoTema>('carregando')

const email = ref('')
const senha = ref('')
const mostrarSenha = ref(false)
const enviando = ref(false)
const erro = ref<string | null>(null)
const brasaoFalhou = ref(false)

const pronto = computed(() => situacao.value === 'ok')
const podeEnviar = computed(() => pronto.value && email.value.trim() !== '' && senha.value !== '' && !enviando.value)

async function carregarTema() {
  if (!dominio) {
    situacao.value = 'desconhecido'
    return
  }
  situacao.value = 'carregando'
  situacao.value = await carregarPorDominio(dominio)
}

onMounted(carregarTema)

/** So rotas internas: evita "open redirect" por ?redirect=https://site-malicioso */
function destinoSeguro(): string {
  const r = route.query.redirect
  return typeof r === 'string' && r.startsWith('/') && !r.startsWith('//') ? r : '/'
}

async function entrar() {
  if (!podeEnviar.value) return
  enviando.value = true
  erro.value = null
  try {
    await auth.entrar(email.value, senha.value, dominio ?? undefined)
    await router.replace(destinoSeguro())
  } catch (e) {
    senha.value = ''
    if (e instanceof ApiError) {
      erro.value = e.status === 0 ? 'Sem conexão com o servidor. Verifique sua internet.' : e.message
    } else {
      erro.value = 'Não foi possível entrar. Tente novamente.'
    }
  } finally {
    enviando.value = false
  }
}
</script>

<template>
  <!--
    Tela de entrada, uma coluna centralizada: a marca "S" Estrutural num anel no topo, o nome logo abaixo,
    e o formulario em cartao. Segue o modo claro/escuro do aparelho. Cabe numa tela so, sem rolar.
  -->
  <main class="relative isolate flex min-h-dvh items-center justify-center overflow-clip px-4 py-[max(1rem,env(safe-area-inset-top))] text-slate-900 dark:text-slate-100">
    <div class="relative z-10 flex w-full max-w-sm flex-col items-center">
      <!-- marca: anel de vidro com o S Estrutural, nome e a frase da identidade -->
      <header class="flex flex-col items-center text-center">
        <MarcaSig class="h-32 w-32 text-slate-900 dark:text-white sm:h-36 sm:w-36 [@media(max-height:680px)]:h-20 [@media(max-height:680px)]:w-20" />
        <p class="mt-3 text-4xl font-bold tracking-[0.22em] text-slate-900 dark:text-white sm:text-5xl [@media(max-height:680px)]:text-3xl">SIG</p>
        <p class="mt-1.5 text-xs font-semibold uppercase tracking-[0.18em] text-slate-500 dark:text-slate-400 sm:text-sm [@media(max-height:680px)]:text-[11px]">
          Inteligência Gerencial
        </p>
      </header>

      <div class="mt-7 w-full">
        <!-- subdominio sem municipio -->
        <div
          v-if="situacao === 'desconhecido'"
          class="vidro-modal rounded-3xl p-8 text-center"
          role="alert"
        >
          <h2 class="titulo-secao">Município não encontrado</h2>
          <p class="mt-2 text-sm leading-relaxed text-slate-600 dark:text-slate-400">
            Este endereço não corresponde a nenhum município ativo. Confira o link recebido da sua prefeitura.
          </p>
        </div>

        <!-- sem rede e sem nada em cache -->
        <div
          v-else-if="situacao === 'erro'"
          class="vidro-modal rounded-3xl p-8 text-center"
          role="alert"
        >
          <h2 class="titulo-secao">Não foi possível carregar</h2>
          <p class="mt-2 text-sm text-slate-600 dark:text-slate-400">Verifique sua conexão e tente novamente.</p>
          <button type="button" class="botao-sig mt-6 w-full rounded-full" @click="carregarTema">Tentar novamente</button>
        </div>

        <form
          v-else
          class="vidro-modal rounded-3xl p-6 sm:p-7"
          novalidate
          :aria-busy="situacao === 'carregando'"
          @submit.prevent="entrar"
        >
          <!-- o municipio e quem esta acessando; a identidade e do SIG -->
          <div class="flex flex-col items-center gap-2 rounded-2xl bg-white p-3 text-center ring-1 ring-inset ring-slate-200 dark:bg-slate-900 dark:ring-white/5">
            <img
              v-if="tema?.brasaoUrl && !brasaoFalhou"
              :src="tema.brasaoUrl"
              :alt="`Brasão de ${tema.nome}`"
              class="h-9 w-9 shrink-0 rounded-lg bg-white object-contain p-1"
              @error="brasaoFalhou = true"
            />
            <span v-else class="h-2.5 w-2.5 shrink-0 rounded-full bg-primary shadow-[0_0_12px_2px_rgb(var(--color-primary)/0.5)]" aria-hidden="true" />
            <div class="min-w-0">
              <p class="text-[0.65rem] font-semibold uppercase tracking-widest text-slate-500 dark:text-slate-400">Você está acessando</p>
              <p v-if="tema" class="truncate text-base font-semibold text-slate-900 dark:text-slate-100">{{ tema.nome }}</p>
              <div v-else class="mx-auto mt-1 h-4 w-44 animate-pulse rounded bg-slate-200 dark:bg-slate-800" aria-hidden="true" />
            </div>
          </div>

          <h2 class="mt-6 text-center text-xl font-bold text-slate-900 dark:text-slate-50 sm:text-2xl [@media(max-height:600px)]:sr-only">Entrar</h2>
          <p class="mt-1 text-center text-sm text-slate-600 dark:text-slate-400 [@media(max-height:760px)]:hidden">
            Use o e-mail institucional cadastrado pela sua prefeitura.
          </p>

          <div class="mt-5 space-y-3.5">
            <div>
              <label for="email" class="sr-only">E-mail</label>
              <div class="relative">
                <svg class="pointer-events-none absolute left-4 top-1/2 h-5 w-5 -translate-y-1/2 text-slate-500 dark:text-slate-400" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                  <rect x="3" y="5" width="18" height="14" rx="2.5" />
                  <path d="m4 7 8 6 8-6" />
                </svg>
                <input
                  id="email"
                  v-model="email"
                  type="email"
                  name="email"
                  autocomplete="username"
                  inputmode="email"
                  autocapitalize="none"
                  spellcheck="false"
                  enterkeyhint="next"
                  placeholder="E-mail institucional"
                  required
                  :disabled="!pronto"
                  class="campo rounded-full pl-12 focus:ring-sig-emerald"
                />
              </div>
            </div>

            <div>
              <label for="senha" class="sr-only">Senha</label>
              <div class="relative">
                <svg class="pointer-events-none absolute left-4 top-1/2 h-5 w-5 -translate-y-1/2 text-slate-500 dark:text-slate-400" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                  <rect x="5" y="11" width="14" height="10" rx="2.5" />
                  <path d="M8 11V8a4 4 0 0 1 8 0v3" />
                </svg>
                <input
                  id="senha"
                  v-model="senha"
                  :type="mostrarSenha ? 'text' : 'password'"
                  name="password"
                  autocomplete="current-password"
                  enterkeyhint="go"
                  placeholder="Senha"
                  required
                  :disabled="!pronto"
                  class="campo rounded-full pl-12 pr-24 focus:ring-sig-emerald"
                />
                <button
                  type="button"
                  class="absolute inset-y-1.5 right-1.5 flex min-w-16 items-center justify-center rounded-full px-3 text-sm font-medium text-emerald-700 transition hover:bg-emerald-500/10 dark:text-emerald-300"
                  :aria-pressed="mostrarSenha"
                  @click="mostrarSenha = !mostrarSenha"
                >
                  {{ mostrarSenha ? 'Ocultar' : 'Mostrar' }}
                </button>
              </div>
            </div>
          </div>

          <p v-if="erro" class="mt-4 rounded-2xl bg-red-500/10 p-3 text-sm text-red-700 ring-1 ring-inset ring-red-500/30 dark:text-red-200" role="alert">
            {{ erro }}
          </p>

          <button type="submit" class="botao-sig mt-6 w-full rounded-full" :disabled="!podeEnviar">
            <svg v-if="enviando" class="h-4 w-4 animate-spin" viewBox="0 0 24 24" fill="none" aria-hidden="true">
              <circle cx="12" cy="12" r="9" stroke="currentColor" stroke-width="3" opacity="0.3" />
              <path d="M21 12a9 9 0 0 0-9-9" stroke="currentColor" stroke-width="3" stroke-linecap="round" />
            </svg>
            {{ enviando ? 'Entrando…' : 'Entrar' }}
          </button>
        </form>

        <p class="mt-4 px-2 text-center text-xs leading-relaxed text-slate-500 dark:text-slate-400 [@media(max-height:600px)]:hidden">
          Acesso restrito a usuários autorizados<template v-if="tema"> de {{ tema.nome }}</template>.
        </p>
      </div>
    </div>
  </main>
</template>
