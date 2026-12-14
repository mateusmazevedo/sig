<script setup lang="ts">
import AbasFinancas from '@/components/fiscal/AbasFinancas.vue'
import { computed, onMounted, ref, watch } from 'vue'
import { buscarServidor, carregarFolhaServidores, listarCompetenciasServidor, listarServidores } from '@/services/folhaServidorService'
import type { FolhaServidorDetalhe, FolhaServidorItem, FolhaServidorRubrica } from '@/types/api'
import { useAuthStore } from '@/stores/authStore'
import { PAPEIS_FOLHA_SERVIDOR } from '@/router/papeis'
import { formatarCompetencia, formatarMoeda } from '@/utils/format'

/**
 * Folha por servidor. Dado pessoal: so Prefeito e Controle Interno chegam aqui (rota e API conferem).
 * Cada abertura de detalhe e consulta ficam registradas na trilha de auditoria do municipio.
 */
const competencias = ref<string[]>([])
const competencia = ref<string>('')
const secretaria = ref('')
const itens = ref<FolhaServidorItem[]>([])
const total = ref(0)
const pagina = ref(0)
const totalPaginas = ref(0)
const carregando = ref(false)
const erro = ref<string | null>(null)
const detalhe = ref<FolhaServidorDetalhe | null>(null)
const carregandoDetalhe = ref(false)

const TAMANHO = 50

/** Carga: so quem le a folha por servidor envia a planilha (o backend confere de novo). */
const auth = useAuthStore()
const podeCarregar = computed(() => auth.temAlgumPapel(...PAPEIS_FOLHA_SERVIDOR))
const arquivoCarga = ref<File | null>(null)
const mesCarga = ref('')
const enviandoCarga = ref(false)
const resultadoCarga = ref<string | null>(null)
const errosCarga = ref<{ linha: number; codigo: string; motivo: string }[]>([])
const totalErrosCarga = ref(0)
const erroCarga = ref<string | null>(null)

function aoEscolherArquivo(e: Event) {
  arquivoCarga.value = (e.target as HTMLInputElement).files?.[0] ?? null
  resultadoCarga.value = null
  errosCarga.value = []
  erroCarga.value = null
}

async function enviarCarga() {
  if (!arquivoCarga.value || !mesCarga.value) return
  enviandoCarga.value = true
  resultadoCarga.value = null
  errosCarga.value = []
  erroCarga.value = null
  try {
    const r = await carregarFolhaServidores(arquivoCarga.value, mesCarga.value)
    resultadoCarga.value = `Competência ${formatarCompetencia(r.competencia)} carregada: ${r.servidores} servidores, ${r.rubricas} rubricas.`
    arquivoCarga.value = null
    competencias.value = await listarCompetenciasServidor()
    competencia.value = r.competencia
  } catch (e) {
    const resp = (e as { response?: { data?: { detalhes?: { erros?: typeof errosCarga.value; totalErros?: number }; detail?: string } } }).response?.data
    if (resp?.detalhes?.erros) {
      errosCarga.value = resp.detalhes.erros
      totalErrosCarga.value = resp.detalhes.totalErros ?? resp.detalhes.erros.length
      erroCarga.value = 'A planilha foi recusada e nada foi gravado. Corrija as linhas abaixo e envie de novo.'
    } else {
      erroCarga.value = resp?.detail ?? 'Não foi possível enviar a planilha.'
    }
  } finally {
    enviandoCarga.value = false
  }
}
const ROTULO_TIPO: Record<FolhaServidorRubrica['tipo'], string> = {
  PROVENTO: 'Proventos',
  GRATIFICACAO: 'Gratificações',
  DEDUCAO: 'Descontos e deduções',
  ENCARGO: 'Encargos patronais',
}

const moeda = (valor: number) => formatarMoeda(valor)

const grupos = (rubricas: FolhaServidorRubrica[]) =>
  (Object.keys(ROTULO_TIPO) as FolhaServidorRubrica['tipo'][])
    .map((tipo) => ({ tipo, rotulo: ROTULO_TIPO[tipo], linhas: rubricas.filter((r) => r.tipo === tipo) }))
    .filter((g) => g.linhas.length > 0)

async function carregarLista(novaPagina = 0) {
  if (!competencia.value) return
  carregando.value = true
  erro.value = null
  try {
    const r = await listarServidores(competencia.value, secretaria.value.trim() || undefined, novaPagina, TAMANHO)
    itens.value = r.conteudo
    total.value = r.total
    pagina.value = r.pagina
    totalPaginas.value = r.totalPaginas
  } catch {
    erro.value = 'Não foi possível carregar a folha desta competência.'
  } finally {
    carregando.value = false
  }
}

async function abrir(id: string) {
  carregandoDetalhe.value = true
  detalhe.value = null
  try {
    detalhe.value = await buscarServidor(id)
  } catch {
    erro.value = 'Não foi possível abrir o detalhe deste servidor.'
  } finally {
    carregandoDetalhe.value = false
  }
}


onMounted(async () => {
  try {
    competencias.value = await listarCompetenciasServidor()
    competencia.value = competencias.value[0] ?? ''
  } catch {
    erro.value = 'Não foi possível carregar as competências.'
  }
})

watch(competencia, () => {
  detalhe.value = null
  carregarLista(0)
})

let debounce: ReturnType<typeof setTimeout> | undefined
watch(secretaria, () => {
  clearTimeout(debounce)
  debounce = setTimeout(() => carregarLista(0), 300)
})
</script>

<template>
  <main class="relative w-full space-y-8 px-4 pb-12 pt-4 sm:px-6">
      <AbasFinancas />
    <header class="flex flex-wrap items-end justify-between gap-x-8 gap-y-5 border-b border-slate-200 pb-6 dark:border-slate-800">
      <div>
        <p class="rotulo-secao">Fiscal · Pessoal</p>
        <h1 class="titulo-secao">Folha por servidor</h1>
        <p class="mt-1 text-sm text-slate-500">
          Salário, encargos, deduções e gratificações de cada servidor. CPF mascarado. Acesso restrito e registrado na auditoria.
        </p>
      </div>
      <div class="flex flex-wrap items-end gap-4">
        <label class="block">
          <span class="rotulo-secao">Competência</span>
          <select v-model="competencia" class="campo mt-1" :disabled="!competencias.length">
            <option v-for="c in competencias" :key="c" :value="c">{{ formatarCompetencia(c) }}</option>
          </select>
        </label>
        <label class="block">
          <span class="rotulo-secao">Secretaria</span>
          <input v-model="secretaria" type="search" class="campo mt-1" placeholder="Filtrar secretaria" />
        </label>
      </div>
    </header>

    <details v-if="podeCarregar" class="cartao group" :open="!competencias.length">
      <summary class="flex cursor-pointer list-none items-center justify-between gap-4">
        <span class="titulo-secao">Carregar folha da competência</span>
        <span class="text-xs text-slate-500 group-open:hidden">Mostrar</span>
        <span class="hidden text-xs text-slate-500 group-open:inline">Ocultar</span>
      </summary>
      <p class="mt-3 text-sm text-slate-600 dark:text-slate-400">
        Planilha (.csv ou .xlsx) com uma linha por rubrica: matrícula, nome, CPF, secretaria, vínculo, cargo, tipo (PROVENTO, GRATIFICAÇÃO, DESCONTO ou ENCARGO), código, descrição e valor.
        A carga substitui a competência inteira e só grava se todas as linhas estiverem corretas.
      </p>
      <div class="mt-4 flex flex-wrap items-end gap-4">
        <label class="block">
          <span class="rotulo-secao">Competência</span>
          <input v-model="mesCarga" type="month" class="campo mt-1" required />
        </label>
        <label class="block">
          <span class="rotulo-secao">Planilha</span>
          <input type="file" accept=".csv,.xlsx" class="mt-1 block text-sm" aria-label="Planilha da folha" @change="aoEscolherArquivo" />
        </label>
        <button type="button" class="botao-primario" :disabled="!arquivoCarga || !mesCarga || enviandoCarga" @click="enviarCarga">
          {{ enviandoCarga ? 'Enviando…' : 'Enviar planilha' }}
        </button>
      </div>
      <p v-if="resultadoCarga" role="status" class="mt-4 text-sm text-emerald-700 dark:text-emerald-400">{{ resultadoCarga }}</p>
      <p v-if="erroCarga" role="alert" class="mt-4 text-sm text-red-700 dark:text-red-300">{{ erroCarga }}</p>
      <div v-if="errosCarga.length" class="mt-3 overflow-x-auto">
        <p class="text-xs text-slate-500">{{ totalErrosCarga }} linha(s) com erro{{ totalErrosCarga > errosCarga.length ? `, mostrando as primeiras ${errosCarga.length}` : '' }}.</p>
        <table class="tabela-fiscal mt-2 w-full">
          <thead><tr><th>Linha</th><th>Código</th><th>Motivo</th></tr></thead>
          <tbody>
            <tr v-for="(e, i) in errosCarga" :key="i"><td class="tabular-nums">{{ e.linha }}</td><td class="id-mono">{{ e.codigo }}</td><td>{{ e.motivo }}</td></tr>
          </tbody>
        </table>
      </div>
    </details>

    <p v-if="erro" class="rounded-lg border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-800 dark:border-red-900 dark:bg-red-950/40 dark:text-red-200">{{ erro }}</p>

    <p v-if="!competencias.length && !erro" class="text-sm text-slate-500">
      Nenhuma folha por servidor carregada ainda. Envie a planilha da competência abaixo.
    </p>

    <div v-else class="grid items-start gap-8 xl:grid-cols-[minmax(0,1fr)_minmax(0,24rem)]">
      <section class="min-w-0 overflow-x-auto rounded-xl border border-slate-200 bg-white dark:border-slate-800 dark:bg-slate-900">
        <table class="tabela-fiscal w-full">
          <thead>
            <tr>
              <th class="text-left">Matrícula</th>
              <th class="text-left">Servidor</th>
              <th class="text-left">Secretaria</th>
              <th class="text-right">Bruto</th>
              <th class="text-right">Deduções</th>
              <th class="text-right">Líquido</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="s in itens"
              :key="s.id"
              class="cursor-pointer"
              :class="detalhe?.id === s.id ? 'bg-slate-100 dark:bg-slate-800' : ''"
              @click="abrir(s.id)"
            >
              <td class="id-mono">{{ s.matricula }}</td>
              <td>
                <div class="font-medium text-slate-800 dark:text-slate-200">{{ s.nome }}</div>
                <div class="id-mono">{{ s.cpfMascarado }} · {{ s.cargo ?? s.vinculo }}</div>
              </td>
              <td>{{ s.secretaria }}</td>
              <td class="text-right tabular-nums">{{ formatarMoeda(s.bruto) }}</td>
              <td class="text-right tabular-nums">{{ formatarMoeda(s.deducoes) }}</td>
              <td class="text-right font-semibold tabular-nums">{{ formatarMoeda(s.liquido) }}</td>
            </tr>
            <tr v-if="!carregando && !itens.length">
              <td colspan="6" class="py-8 text-center text-sm text-slate-500">Nenhum servidor nesta competência e filtro.</td>
            </tr>
          </tbody>
        </table>
        <footer class="flex items-center justify-between gap-3 border-t border-slate-200 px-5 py-4 text-sm text-slate-500 dark:border-slate-800">
          <span class="tabular-nums">{{ total }} servidor(es)<span v-if="carregando"> · carregando…</span></span>
          <div class="flex gap-2">
            <button class="btn-tool" :disabled="pagina === 0" @click="carregarLista(pagina - 1)">Anterior</button>
            <span class="tabular-nums">{{ totalPaginas ? pagina + 1 : 0 }}/{{ totalPaginas }}</span>
            <button class="btn-tool" :disabled="pagina + 1 >= totalPaginas" @click="carregarLista(pagina + 1)">Próxima</button>
          </div>
        </footer>
      </section>

      <aside class="space-y-6 rounded-xl border border-slate-200 bg-white p-6 xl:sticky xl:top-6 dark:border-slate-800 dark:bg-slate-900">
        <p v-if="carregandoDetalhe" class="text-sm text-slate-500">Carregando detalhe…</p>
        <p v-else-if="!detalhe" class="py-6 text-sm text-slate-500">Selecione um servidor para ver a composição do salário.</p>
        <div v-else class="space-y-6">
          <div>
            <p class="rotulo-secao">{{ formatarCompetencia(detalhe.competencia) }} · matrícula {{ detalhe.matricula }}</p>
            <h2 class="titulo-secao">{{ detalhe.nome }}</h2>
            <p class="id-mono">{{ detalhe.cpfMascarado }} · {{ detalhe.secretaria }} · {{ detalhe.vinculo }}</p>
          </div>

          <dl class="grid grid-cols-2 gap-x-6 gap-y-4 text-sm">
            <div><dt class="rotulo-secao">Bruto</dt><dd class="tabular-nums">{{ moeda(detalhe.bruto) }}</dd></div>
            <div><dt class="rotulo-secao">Deduções</dt><dd class="tabular-nums">{{ moeda(detalhe.deducoes) }}</dd></div>
            <div><dt class="rotulo-secao">Líquido</dt><dd class="font-semibold tabular-nums">{{ moeda(detalhe.liquido) }}</dd></div>
            <div><dt class="rotulo-secao">Encargos patronais</dt><dd class="tabular-nums">{{ moeda(detalhe.encargosPatronais) }}</dd></div>
          </dl>

          <div v-for="g in grupos(detalhe.rubricas)" :key="g.tipo">
            <p class="rotulo-secao">{{ g.rotulo }}</p>
            <ul class="mt-2 divide-y divide-slate-100 dark:divide-slate-800">
              <li v-for="(r, i) in g.linhas" :key="i" class="flex justify-between gap-4 py-2 text-sm">
                <span>{{ r.descricao }}<span v-if="r.codigo" class="id-mono"> · {{ r.codigo }}</span></span>
                <span class="tabular-nums">{{ formatarMoeda(r.valor) }}</span>
              </li>
            </ul>
          </div>
        </div>
      </aside>
    </div>
  </main>
</template>
