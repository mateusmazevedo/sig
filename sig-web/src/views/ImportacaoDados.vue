<script setup lang="ts">
import BotaoVoltar from '@/components/ui/BotaoVoltar.vue'
import { computed, onMounted, ref } from 'vue'
import { buscarCargas, enviarCarga } from '@/services/importacaoService'
import { useAuthStore } from '@/stores/authStore'
import type { CargaImportacao, ModuloCarga, ResultadoImportacao } from '@/types/api'
import { formatarCompetencia, formatarDataHora } from '@/utils/format'
import { MODULOS_CARGA, MODULOS_DO_MUNICIPIO, mensagemDeFalhaDaCarga, resumoDaCarga, validarArquivo } from '@/utils/importacao'

const auth = useAuthStore()

// secretario carrega so a propria secretaria e nao carrega arrecadacao (e do municipio inteiro)
const soSecretario = computed(() => auth.temAlgumPapel('SECRETARIO') && !auth.temAlgumPapel('PREFEITO', 'FINANCEIRO'))
const modulos = computed(() => MODULOS_CARGA.filter((m) => !(soSecretario.value && MODULOS_DO_MUNICIPIO.includes(m.valor))))

const mesAnterior = () => {
  const d = new Date()
  d.setDate(1)
  d.setMonth(d.getMonth() - 1)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`
}

const modulo = ref<ModuloCarga>('FOLHA')
const competencia = ref(mesAnterior())
const arquivo = ref<File | null>(null)
const aviso = ref<string | null>(null)
const arrastando = ref(false)
const processando = ref(false)
const resultado = ref<ResultadoImportacao | null>(null)
const falha = ref<string | null>(null)
const historico = ref<CargaImportacao[]>([])
const entrada = ref<HTMLInputElement | null>(null)

const moduloAtual = computed(() => MODULOS_CARGA.find((m) => m.valor === modulo.value))
const podeEnviar = computed(() => !!arquivo.value && !!competencia.value && !processando.value)
const rotuloModulo = (v: ModuloCarga) => MODULOS_CARGA.find((m) => m.valor === v)?.rotulo ?? v

function escolher(f: File | null | undefined) {
  resultado.value = null
  falha.value = null
  if (!f) return
  aviso.value = validarArquivo(f.name, f.size)
  arquivo.value = aviso.value ? null : f
}
function aoSoltar(e: DragEvent) {
  arrastando.value = false
  escolher(e.dataTransfer?.files?.[0])
}
function aoEscolher(e: Event) {
  escolher((e.target as HTMLInputElement).files?.[0])
}

async function carregarHistorico() {
  try {
    historico.value = await buscarCargas()
  } catch {
    historico.value = []
  }
}

async function enviar() {
  if (!arquivo.value || processando.value) return
  processando.value = true
  resultado.value = null
  falha.value = null
  try {
    resultado.value = await enviarCarga(arquivo.value, modulo.value, competencia.value)
    arquivo.value = null
    if (entrada.value) entrada.value.value = ''
    void carregarHistorico()
  } catch (e) {
    falha.value = mensagemDeFalhaDaCarga(e)
  } finally {
    processando.value = false
  }
}

onMounted(carregarHistorico)
</script>

<template>
  <main class="relative mx-auto w-full max-w-4xl px-4 pb-[calc(env(safe-area-inset-bottom)+3rem)] pt-8 sm:px-6 sm:pt-10 lg:px-8">
  <BotaoVoltar />
  <div class="mt-6">
    <p class="rotulo-secao">Carga de dados</p>
    <h1 class="mt-2 titulo-pagina">Importação de planilhas</h1>
    <p class="mt-2 max-w-3xl text-sm text-slate-600 dark:text-slate-400">
      Envie a planilha (.xlsx ou .csv) do módulo e da competência. O município e a secretaria vêm do seu acesso: uma linha de
      outra secretaria cancela a carga inteira, e reenviar a mesma competência substitui os valores, sem duplicar.
    </p>
  </div>

  <section class="mt-8 grid gap-6 rounded-2xl border border-slate-300 bg-white p-6 shadow-sm sm:p-8 dark:border-slate-700 dark:bg-slate-900" aria-labelledby="titulo-envio">
    <h2 id="titulo-envio" class="sr-only">Enviar planilha</h2>
    <div class="grid gap-5 sm:grid-cols-2">
      <label class="grid gap-1.5 text-sm font-medium text-slate-700 dark:text-slate-300">
        Módulo
        <select v-model="modulo" class="campo border border-slate-300 dark:border-slate-700" :disabled="processando">
          <option v-for="m in modulos" :key="m.valor" :value="m.valor">{{ m.rotulo }}</option>
        </select>
      </label>
      <label class="grid gap-1.5 text-sm font-medium text-slate-700 dark:text-slate-300">
        Competência
        <input v-model="competencia" type="month" class="campo border border-slate-300 dark:border-slate-700" :disabled="processando" required />
      </label>
    </div>
    <div v-if="moduloAtual" class="grid gap-2 text-sm text-slate-700 dark:text-slate-300">
      <p class="font-medium">Colunas lidas</p>
      <p class="flex flex-wrap items-center gap-1.5">
        <code v-for="c in moduloAtual.colunas" :key="c" class="rounded bg-slate-200 px-1.5 py-0.5 text-sm text-slate-900 dark:bg-slate-700 dark:text-slate-100">{{ c }}</code>
        <template v-if="moduloAtual.opcionais.length">
          <span class="ml-1 text-xs text-slate-600 dark:text-slate-400">opcional:</span>
          <code v-for="c in moduloAtual.opcionais" :key="c" class="rounded border border-dashed border-slate-400 px-1.5 py-0.5 text-sm text-slate-700 dark:border-slate-500 dark:text-slate-300">{{ c }}</code>
        </template>
      </p>
      <p class="text-xs text-slate-600 dark:text-slate-400">Acentos, maiúsculas e separadores do cabeçalho não importam.</p>
    </div>

    <div
      class="flex min-h-56 cursor-pointer flex-col items-center justify-center gap-3 rounded-2xl border-2 border-dashed px-6 py-10 text-center transition-colors focus-visible:outline focus-visible:outline-2 focus-visible:outline-primary"
      :class="
        arrastando
          ? 'border-primary bg-primary/10'
          : arquivo
            ? 'border-emerald-600 bg-emerald-50 dark:border-emerald-500 dark:bg-emerald-950/30'
            : 'border-slate-400 bg-slate-100 hover:border-primary hover:bg-slate-200/70 dark:border-slate-500 dark:bg-slate-800/50 dark:hover:border-primary dark:hover:bg-slate-800'
      "
      role="button"
      tabindex="0"
      :aria-label="arquivo ? `Arquivo selecionado: ${arquivo.name}. Ativar para trocar.` : 'Arraste a planilha aqui ou ative para escolher'"
      @click="entrada?.click()"
      @keydown.enter.prevent="entrada?.click()"
      @keydown.space.prevent="entrada?.click()"
      @dragover.prevent="arrastando = true"
      @dragleave.prevent="arrastando = false"
      @drop.prevent="aoSoltar"
    >
      <svg class="h-14 w-14 text-slate-500 dark:text-slate-400" :class="arquivo ? '!text-emerald-600 dark:!text-emerald-400' : arrastando ? '!text-primary' : ''" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
        <template v-if="arquivo">
          <path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z" />
          <path d="M14 2v6h6M8 13h8M8 17h8M10 9H8" />
        </template>
        <template v-else>
          <path d="M4 14.9A7 7 0 1 1 15.7 8h1.8a4.5 4.5 0 0 1 2.5 8.2" />
          <path d="M12 12v9m0-9-3 3m3-3 3 3" />
        </template>
      </svg>
      <p v-if="arquivo" class="text-base font-semibold text-slate-900 dark:text-white">{{ arquivo.name }}</p>
      <p v-else class="text-base font-semibold text-slate-900 dark:text-white">Arraste a planilha para cá</p>
      <p class="text-sm text-slate-600 dark:text-slate-400">{{ arquivo ? 'Clique para trocar o arquivo' : 'ou clique para escolher · .xlsx ou .csv · até 10 MB' }}</p>
      <input ref="entrada" type="file" class="hidden" accept=".xlsx,.csv" @change="aoEscolher" />
    </div>
    <p v-if="aviso" class="text-sm text-red-700 dark:text-red-300" role="alert">{{ aviso }}</p>

    <div class="flex flex-wrap items-center gap-3">
      <button
        type="button"
        class="inline-flex min-h-12 items-center justify-center gap-2 rounded-xl px-6 text-sm font-semibold transition"
        :class="podeEnviar ? 'bg-primary text-primary-contrast shadow-md hover:bg-primary-dark active:scale-[0.98]' : 'cursor-not-allowed bg-slate-200 text-slate-500 dark:bg-slate-800 dark:text-slate-500'"
        :disabled="!podeEnviar" :aria-busy="processando" @click="enviar">
        {{ processando ? 'Processando...' : 'Importar planilha' }}
      </button>
      <p v-if="processando" class="text-sm text-slate-600 dark:text-slate-400" role="status">
        Lendo a planilha e gravando as linhas. Não feche esta tela.
      </p>
    </div>

    <div v-if="resultado" class="rounded-xl border border-slate-200 p-4 dark:border-slate-700" role="status">
      <p class="text-sm font-semibold" :class="resultado.comErro ? 'text-amber-800 dark:text-amber-300' : 'text-emerald-800 dark:text-emerald-300'">
        {{ resumoDaCarga(resultado) }}
      </p>
      <p class="mt-1 text-xs text-slate-600 dark:text-slate-400">
        {{ rotuloModulo(resultado.modulo) }} · competência {{ formatarCompetencia(resultado.competencia) }} · {{ resultado.totalLinhas }} linhas lidas
      </p>
      <ul v-if="resultado.erros.length" class="mt-3 grid gap-1 text-sm text-slate-800 dark:text-slate-200">
        <li v-for="e in resultado.erros" :key="e.linha">
          <span class="font-semibold">Linha {{ e.linha }}:</span> {{ e.mensagem }}
        </li>
      </ul>
      <p v-if="resultado.errosTruncados" class="mt-2 text-xs text-slate-600 dark:text-slate-400">Só os primeiros erros são listados.</p>
    </div>
    <p v-if="falha" class="rounded-xl border border-red-300 p-4 text-sm text-red-700 dark:border-red-800 dark:text-red-300" role="alert">{{ falha }}</p>
  </section>

  <section class="mt-8" aria-labelledby="titulo-historico">
    <h2 id="titulo-historico" class="rotulo-secao">Últimas cargas</h2>
    <p v-if="!historico.length" class="mt-3 text-sm text-slate-600 dark:text-slate-400">Nenhuma carga enviada ainda.</p>
    <div v-else class="vidro mt-3 overflow-x-auto">
      <table class="w-full text-left text-sm">
        <thead class="text-xs uppercase tracking-wide text-slate-600 dark:text-slate-400">
          <tr>
            <th scope="col" class="px-4 py-2">Quando</th>
            <th scope="col" class="px-4 py-2">Módulo</th>
            <th scope="col" class="px-4 py-2">Competência</th>
            <th scope="col" class="px-4 py-2">Arquivo</th>
            <th scope="col" class="px-4 py-2">Linhas</th>
            <th scope="col" class="px-4 py-2">Por</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="c in historico" :key="c.id" class="border-t border-slate-200 dark:border-slate-700">
            <td class="whitespace-nowrap px-4 py-2">{{ formatarDataHora(c.criadoEm) }}</td>
            <td class="px-4 py-2">{{ rotuloModulo(c.modulo) }}</td>
            <td class="px-4 py-2">{{ formatarCompetencia(c.competencia) }}</td>
            <td class="max-w-56 truncate px-4 py-2" :title="c.arquivoNome">{{ c.arquivoNome }}</td>
            <td class="whitespace-nowrap px-4 py-2">{{ c.importadas }} ok<span v-if="c.comErro"> · {{ c.comErro }} com erro</span></td>
            <td class="px-4 py-2">{{ c.usuario }}</td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
  </main>
</template>
