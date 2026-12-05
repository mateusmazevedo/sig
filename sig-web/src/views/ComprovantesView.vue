<script setup lang="ts">
import BotaoExportarPdf from '@/components/ui/BotaoExportarPdf.vue'
import { computed, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import ModalBase from '@/components/ui/ModalBase.vue'
import { useAuthStore } from '@/stores/authStore'
import { ApiError } from '@/services/api'
import { listarContratos } from '@/services/contratosService'
import {
  abrirCompetencia,
  buscarLiberacao,
  listarComprovantes,
  rejeitarComprovante,
  validarComprovante,
} from '@/services/comprovantesService'
import type { ComprovanteItem, ContratoItem, LiberacaoPagamento, StatusComprovante, TipoComprovante } from '@/types/api'
import { formatarDataHora } from '@/utils/format'
import {
  ROTULO_COMPROVANTE,
  ROTULO_STATUS_COMPROVANTE,
  competenciaAtual,
  ordenarComprovantes,
  rotuloCompetencia,
} from '@/utils/contratos'

/**
 * Comprovantes de recolhimento (GFIP, INSS, FGTS) por contrato e competencia.
 *  - o fiscal valida ou rejeita (com motivo) o que a terceirizada enviou;
 *  - o financeiro e a gestao veem se a nota da competencia pode ser liquidada: a API calcula isso,
 *    nao existe botao de "liberar". O painel mostra a decisao e o que falta.
 */
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const podeValidar = computed(() => auth.temAlgumPapel('FISCAL'))
const podeAbrir = computed(() => auth.temAlgumPapel('GESTOR_CONTRATO'))

const MOTIVO_MIN = 5
const MOTIVO_MAX = 2000

const contratos = ref<ContratoItem[]>([])
const carregandoContratos = ref(true)
const erroContratos = ref(false)

const contratoId = ref<string>(typeof route.query.contratoId === 'string' ? route.query.contratoId : '')
const competencia = ref<string>(typeof route.query.competencia === 'string' ? route.query.competencia : competenciaAtual())

const comprovantes = ref<ComprovanteItem[]>([])
const liberacao = ref<LiberacaoPagamento | null>(null)
const carregando = ref(false)
const erro = ref<string | null>(null)
const ocupado = ref<string | null>(null)
const aviso = ref<{ tipo: 'ok' | 'erro'; texto: string } | null>(null)

const contratoSelecionado = computed(() => contratos.value.find((c) => c.id === contratoId.value) ?? null)
const lista = computed(() => ordenarComprovantes(comprovantes.value))
const semCompetencia = computed(() => !carregando.value && !erro.value && comprovantes.value.length === 0 && !!contratoId.value)

function mensagemDe(e: unknown, padrao: string): string {
  return e instanceof ApiError && e.message ? e.message : padrao
}

async function carregarContratos() {
  carregandoContratos.value = true
  erroContratos.value = false
  try {
    const pag = await listarContratos({ status: 'VIGENTE', pagina: 0, tamanho: 100, ordenacao: 'numero,asc' })
    contratos.value = pag.conteudo
    if (!contratoId.value && pag.conteudo.length > 0) contratoId.value = pag.conteudo[0]!.id
  } catch {
    erroContratos.value = true
  } finally {
    carregandoContratos.value = false
  }
}

async function carregarPainel() {
  if (!contratoId.value || !/^\d{4}-\d{2}$/.test(competencia.value)) return
  carregando.value = true
  erro.value = null
  try {
    const [lista, lib] = await Promise.all([
      listarComprovantes(contratoId.value, competencia.value),
      buscarLiberacao(contratoId.value, competencia.value, true).catch(() => null),
    ])
    comprovantes.value = lista
    liberacao.value = lib
  } catch (e) {
    comprovantes.value = []
    liberacao.value = null
    erro.value = mensagemDe(e, 'Não foi possível carregar os comprovantes desta competência.')
  } finally {
    carregando.value = false
  }
}

function sincronizarUrl() {
  void router.replace({ name: 'comprovantes', query: { contratoId: contratoId.value || undefined, competencia: competencia.value } })
}

watch([contratoId, competencia], () => {
  sincronizarUrl()
  void carregarPainel()
})

// Sem contrato na URL, a troca do contrato padrao (watch) dispara a primeira carga; com ele, carregamos aqui.
onMounted(async () => {
  const veioComContrato = !!contratoId.value
  await carregarContratos()
  if (veioComContrato) await carregarPainel()
})

function mostrarAviso(tipo: 'ok' | 'erro', texto: string) {
  aviso.value = { tipo, texto }
  window.setTimeout(() => {
    if (aviso.value?.texto === texto) aviso.value = null
  }, 4500)
}

async function validar(c: ComprovanteItem) {
  ocupado.value = c.id
  try {
    const atualizado = await validarComprovante(c.id)
    substituir(atualizado)
    mostrarAviso('ok', `${ROTULO_COMPROVANTE[c.tipo].nome} validado.`)
    liberacao.value = await buscarLiberacao(contratoId.value, competencia.value, true).catch(() => liberacao.value)
  } catch (e) {
    mostrarAviso('erro', mensagemDe(e, 'Não foi possível validar. Tente de novo.'))
  } finally {
    ocupado.value = null
  }
}

function substituir(atualizado: ComprovanteItem) {
  comprovantes.value = comprovantes.value.map((x) => (x.id === atualizado.id ? atualizado : x))
}

/* ------------------------- rejeicao (motivo obrigatorio) ------------------------- */
const rejeitando = ref<ComprovanteItem | null>(null)
const motivo = ref('')
const motivoValido = computed(() => motivo.value.trim().length >= MOTIVO_MIN)

function abrirRejeicao(c: ComprovanteItem) {
  motivo.value = ''
  rejeitando.value = c
}

async function confirmarRejeicao() {
  const c = rejeitando.value
  if (!c || !motivoValido.value || ocupado.value) return
  ocupado.value = c.id
  try {
    const atualizado = await rejeitarComprovante(c.id, motivo.value.trim())
    substituir(atualizado)
    rejeitando.value = null
    mostrarAviso('ok', `${ROTULO_COMPROVANTE[c.tipo].nome} rejeitado. A terceirizada será avisada para reenviar.`)
    liberacao.value = await buscarLiberacao(contratoId.value, competencia.value, true).catch(() => liberacao.value)
  } catch (e) {
    mostrarAviso('erro', mensagemDe(e, 'Não foi possível rejeitar. Tente de novo.'))
  } finally {
    ocupado.value = null
  }
}

/* ------------------------- abrir competencia ------------------------- */
async function abrir() {
  if (!contratoId.value || ocupado.value) return
  ocupado.value = 'abrir'
  try {
    comprovantes.value = await abrirCompetencia(contratoId.value, competencia.value)
    liberacao.value = await buscarLiberacao(contratoId.value, competencia.value, true).catch(() => null)
    mostrarAviso('ok', `Competência ${rotuloCompetencia(competencia.value)} aberta. Os três comprovantes aguardam envio.`)
  } catch (e) {
    mostrarAviso('erro', mensagemDe(e, 'Não foi possível abrir a competência.'))
  } finally {
    ocupado.value = null
  }
}

/* ------------------------- apresentacao ------------------------- */
const CLASSE_STATUS: Record<StatusComprovante, string> = {
  PENDENTE: 'badge-neutro',
  ENVIADO: 'badge-alerta',
  VALIDADO: 'badge-sucesso',
  REJEITADO: 'badge-critico',
}

const ROTULO_MODO: Record<LiberacaoPagamento['modo'], string> = {
  ALERTA: 'Modo alerta: o pagamento segue, com aviso do que falta.',
  BLOQUEIO: 'Modo bloqueio: só segue com os três comprovantes validados.',
}

function pendenteLabel(t: TipoComprovante) {
  return ROTULO_COMPROVANTE[t].nome
}
</script>

<template>
  <div class="relative min-h-dvh overflow-x-clip">
    <main class="relative mx-auto max-w-5xl px-4 pb-[calc(env(safe-area-inset-bottom)+3rem)] pt-8 sm:px-6 sm:pt-10 lg:px-8">
      <p class="rotulo-secao">Comprovantes</p>
      <h1 class="mt-3 titulo-pagina">Recolhimentos da terceirização</h1>
      <p class="mt-2 max-w-2xl text-sm text-slate-600 dark:text-slate-400">
        GFIP, INSS e FGTS de cada contrato, por competência. Valide o que foi enviado ou rejeite com motivo; a nota só é liquidada com a documentação em dia.
      </p>

      <!-- escolha do contrato e da competencia -->
      <section class="vidro mt-8 grid gap-4 rounded-2xl p-5 sm:grid-cols-[minmax(0,1fr)_12rem] sm:p-6" aria-label="Contrato e competência">
        <div>
          <label for="contrato-comprovante" class="block text-sm font-medium text-slate-700 dark:text-slate-300">Contrato</label>
          <select
            id="contrato-comprovante"
            v-model="contratoId"
            class="campo mt-1.5"
            :disabled="carregandoContratos || contratos.length === 0"
          >
            <option v-if="carregandoContratos" value="">Carregando contratos…</option>
            <option v-else-if="contratos.length === 0" value="">Nenhum contrato vigente</option>
            <option v-for="c in contratos" :key="c.id" :value="c.id">{{ c.numero }}/{{ c.ano }} · {{ c.fornecedorRazaoSocial }}</option>
          </select>
          <p v-if="erroContratos" class="mt-2 text-sm text-red-700 dark:text-red-300">Não foi possível carregar os contratos. <button type="button" class="underline" @click="carregarContratos">Tentar de novo</button></p>
        </div>
        <div>
          <label for="competencia-comprovante" class="block text-sm font-medium text-slate-700 dark:text-slate-300">Competência</label>
          <input id="competencia-comprovante" v-model="competencia" type="month" class="campo mt-1.5" />
        </div>
      </section>

      <p v-if="aviso" role="status" class="mt-4 rounded-xl p-3 text-sm font-medium ring-1 ring-inset" :class="aviso.tipo === 'ok' ? 'bg-emerald-500/10 text-emerald-800 ring-emerald-500/25 dark:text-emerald-200' : 'bg-red-500/10 text-red-800 ring-red-500/25 dark:text-red-200'">
        {{ aviso.texto }}
      </p>

      <div v-if="!contratoId && !carregandoContratos" class="vidro mt-6 rounded-2xl p-8 text-center">
        <p class="text-lg font-semibold text-slate-900 dark:text-slate-100">Nenhum contrato vigente para acompanhar</p>
        <p class="mt-2 text-sm text-slate-600 dark:text-slate-400">Quando houver um contrato vigente, os comprovantes aparecem aqui.</p>
      </div>

      <template v-else-if="contratoId">
        <!-- decisao de liquidacao -->
        <section v-if="liberacao" class="vidro mt-6 rounded-2xl p-5 sm:p-6" aria-labelledby="titulo-liberacao">
          <div class="flex flex-wrap items-center justify-between gap-3">
            <div>
              <p id="titulo-liberacao" class="rotulo-secao">Liquidação · {{ rotuloCompetencia(competencia) }}</p>
              <p class="mt-2 text-lg font-semibold" :class="liberacao.pagamentoLiberado ? 'text-emerald-700 dark:text-emerald-300' : 'text-red-700 dark:text-red-300'">
                {{ !liberacao.pagamentoLiberado ? 'Pagamento bloqueado' : liberacao.pendentes.length > 0 ? 'Pagamento liberado com alerta' : 'Pagamento liberado' }}
              </p>
            </div>
            <span class="badge uppercase tracking-wide" :class="liberacao.modo === 'BLOQUEIO' ? 'badge-critico' : 'badge-alerta'">
              {{ liberacao.modo === 'BLOQUEIO' ? 'Bloqueio' : 'Alerta' }}
            </span>
          </div>
          <p class="mt-3 text-sm text-slate-700 dark:text-slate-300">{{ ROTULO_MODO[liberacao.modo] }}</p>
          <p v-if="liberacao.motivo" class="mt-2 text-sm text-slate-600 dark:text-slate-400">{{ liberacao.motivo }}</p>
          <p v-if="liberacao.pendentes.length > 0" class="mt-3 text-sm font-medium text-slate-800 dark:text-slate-200">
            Faltam: {{ liberacao.pendentes.map(pendenteLabel).join(', ') }}
          </p>
        </section>

        <!-- os tres comprovantes da competencia -->
        <div v-if="carregando" class="mt-6 grid gap-4 xl:grid-cols-3" aria-busy="true">
          <div v-for="n in 3" :key="n" class="h-56 animate-pulse rounded-2xl bg-slate-50 ring-1 ring-inset ring-slate-200  dark:bg-slate-900 dark:ring-slate-600" />
        </div>

        <div v-else-if="erro" class="vidro mt-6 rounded-2xl p-6 text-center">
          <p class="text-lg font-semibold text-slate-900 dark:text-slate-100">{{ erro }}</p>
          <button type="button" class="botao-primario mt-4" @click="carregarPainel">Tentar novamente</button>
        </div>

        <div v-else-if="semCompetencia" class="vidro mt-6 rounded-2xl p-8 text-center">
          <p class="text-lg font-semibold text-slate-900 dark:text-slate-100">Competência {{ rotuloCompetencia(competencia) }} ainda não aberta</p>
          <p class="mt-2 text-sm text-slate-600 dark:text-slate-400">
            Ao abrir, o sistema cria os três comprovantes (GFIP, INSS e FGTS) para a terceirizada enviar.
          </p>
          <button v-if="podeAbrir" type="button" class="botao-primario mt-6" :disabled="ocupado === 'abrir'" @click="abrir">
            {{ ocupado === 'abrir' ? 'Abrindo…' : 'Abrir competência' }}
          </button>
          <p v-else class="mt-4 text-sm text-slate-500 dark:text-slate-400">Somente o gestor do contrato abre a competência.</p>
        </div>

        <ul v-else class="mt-6 grid gap-4 xl:grid-cols-3" aria-label="Comprovantes da competência">
          <li v-for="c in lista" :key="c.id" class="cartao flex flex-col">
            <div class="flex items-start justify-between gap-3">
              <div class="min-w-0">
                <p class="text-lg font-semibold text-slate-900 dark:text-slate-100">{{ ROTULO_COMPROVANTE[c.tipo].nome }}</p>
                <p class="mt-1 text-xs text-slate-500 dark:text-slate-400">{{ ROTULO_COMPROVANTE[c.tipo].descricao }}</p>
              </div>
              <span class="shrink-0 badge" :class="CLASSE_STATUS[c.status]">
                {{ ROTULO_STATUS_COMPROVANTE[c.status] }}
              </span>
            </div>

            <div class="mt-4 flex-1 text-sm">
              <template v-if="c.status === 'PENDENTE'">
                <p class="text-slate-600 dark:text-slate-400">A terceirizada ainda não enviou este documento.</p>
              </template>

              <template v-else>
                <dl class="space-y-2">
                  <div v-if="c.arquivoNome">
                    <dt class="text-xs text-slate-500 dark:text-slate-400">Arquivo</dt>
                    <dd class="truncate font-medium text-slate-800 dark:text-slate-200" :title="c.arquivoNome">{{ c.arquivoNome }}</dd>
                  </div>
                  <div v-if="c.numeroDocumento">
                    <dt class="text-xs text-slate-500 dark:text-slate-400">Número do documento</dt>
                    <dd class="font-medium tabular-nums text-slate-800 dark:text-slate-200">{{ c.numeroDocumento }}</dd>
                  </div>
                  <div v-if="c.enviadoEm">
                    <dt class="text-xs text-slate-500 dark:text-slate-400">Enviado</dt>
                    <dd class="text-slate-800 dark:text-slate-200">{{ formatarDataHora(c.enviadoEm) }}<span v-if="c.enviadoPor"> · {{ c.enviadoPor }}</span></dd>
                  </div>
                  <div v-if="c.validadoEm">
                    <dt class="text-xs text-slate-500 dark:text-slate-400">Validado</dt>
                    <dd class="text-slate-800 dark:text-slate-200">{{ formatarDataHora(c.validadoEm) }}<span v-if="c.validadoPor"> · {{ c.validadoPor }}</span></dd>
                  </div>
                  <div v-if="c.arquivoHashSha256">
                    <dt class="text-xs text-slate-500 dark:text-slate-400">Integridade (SHA-256)</dt>
                    <dd class="truncate font-mono text-xs text-slate-600 dark:text-slate-400" :title="c.arquivoHashSha256">{{ c.arquivoHashSha256.slice(0, 16) }}…</dd>
                  </div>
                </dl>
                <p v-if="c.status === 'REJEITADO' && c.motivoRejeicao" class="mt-4 rounded-xl bg-red-500/10 p-3 text-sm text-red-800 ring-1 ring-inset ring-red-500/25 dark:text-red-200">
                  <span class="font-semibold">Motivo:</span> {{ c.motivoRejeicao }}
                </p>
              </template>
            </div>

            <BotaoExportarPdf
              v-if="c.status !== 'PENDENTE'"
              :rota="`/api/v1/comprovantes/${encodeURIComponent(c.id)}/exportar`"
              :nome-padrao="`comprovante-${c.tipo.toLowerCase()}.pdf`"
              rotulo="Baixar relatório"
              class="mt-5 w-full"
            />
            <div v-if="podeValidar && c.status === 'ENVIADO'" class="mt-3 grid grid-cols-2 gap-2">
              <button type="button" class="botao-vidro justify-center" :disabled="ocupado === c.id" @click="abrirRejeicao(c)">Rejeitar</button>
              <button type="button" class="botao-primario justify-center" :disabled="ocupado === c.id" @click="validar(c)">
                {{ ocupado === c.id ? 'Validando…' : 'Validar' }}
              </button>
            </div>
          </li>
        </ul>

        <p v-if="!semCompetencia && !carregando && !erro && !podeValidar && lista.some((c) => c.status === 'ENVIADO')" class="mt-4 text-sm text-slate-500 dark:text-slate-400">
          Há documentos aguardando validação do fiscal do contrato.
        </p>

        <p v-if="contratoSelecionado" class="mt-6 text-xs text-slate-500 dark:text-slate-400">
          Contrato {{ contratoSelecionado.numero }}/{{ contratoSelecionado.ano }} ·
          <RouterLink :to="{ name: 'contrato', params: { id: contratoSelecionado.id } }" class="text-primary underline-offset-4 hover:underline">ver detalhes e aditivos</RouterLink>
        </p>
      </template>
    </main>

    <!-- rejeicao: motivo obrigatorio, registrado para a terceirizada -->
    <ModalBase :aberto="rejeitando !== null" titulo-id="titulo-rejeicao" @fechar="rejeitando = null">
      <form @submit.prevent="confirmarRejeicao">
        <h2 id="titulo-rejeicao" class="titulo-secao">
          Rejeitar {{ rejeitando ? ROTULO_COMPROVANTE[rejeitando.tipo].nome : '' }}
        </h2>
        <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">Diga o que está errado. O motivo fica registrado e a terceirizada precisa reenviar.</p>
        <label for="motivo-rejeicao" class="mt-5 block text-sm font-medium text-slate-700 dark:text-slate-300">Motivo</label>
        <textarea
          id="motivo-rejeicao"
          v-model="motivo"
          :maxlength="MOTIVO_MAX"
          rows="4"
          class="campo mt-2 min-h-28 py-3"
          placeholder="Ex.: o valor recolhido não confere com a folha de março."
          required
        />
        <p class="mt-2 text-right text-xs text-slate-500 dark:text-slate-400">{{ motivo.length }}/{{ MOTIVO_MAX }}</p>
        <div class="mt-5 grid grid-cols-2 gap-3">
          <button type="button" class="botao-vidro justify-center" @click="rejeitando = null">Cancelar</button>
          <button type="submit" class="botao-primario justify-center" :disabled="!motivoValido || ocupado !== null">
            {{ ocupado ? 'Enviando…' : 'Rejeitar' }}
          </button>
        </div>
      </form>
    </ModalBase>
  </div>
</template>
