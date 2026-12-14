<script setup lang="ts">
/**
 * Processo em TELA DIVIDIDA (master-detail, no estilo SEI):
 *  - esquerda (30%): a "Arvore do processo": Capa, Despachos (um por etapa concluida, mais a etapa atual) e Anexos;
 *  - direita (70%): o "Visualizador" do no escolhido, com a barra de ferramentas fixa no topo.
 * As acoes da barra sao as reais do fluxo: o que o usuario pode fazer vem da fila de despacho dele (acoes habilitadas e
 * motivo do bloqueio); o que nao esta na mesa dele aparece desabilitado, com o motivo no tooltip.
 */
import { useNow } from '@vueuse/core'
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import BotaoExportarPdf from '@/components/ui/BotaoExportarPdf.vue'
import PontoStatus from '@/components/ui/PontoStatus.vue'
import { baixarAnexo, enviarAnexo, formatarTamanho, listarAnexos } from '@/services/anexoService'
import { ApiError } from '@/services/api'
import { buscarFilaDespacho } from '@/services/despachoService'
import {
  anotarProcesso,
  buscarAuditoria,
  buscarLinhaDoTempo,
  buscarMesasDestino,
  definirAcompanhamento,
  encaminharMesa,
  estaAcompanhando,
  listarAnotacoes,
  tramitar,
  type AnotacaoProcesso,
} from '@/services/processoService'
import { useAuthStore } from '@/stores/authStore'
import { govBrDisponivel, guardarRetorno, obterUrlAutorizacao } from '@/services/govbrService'
import { criarLoteAssinatura } from '@/services/loteAssinaturaService'
import { useCarrinhoAssinatura } from '@/stores/carrinhoAssinatura'
import { useNotificationStore } from '@/stores/notificationStore'
import type { AnexoProcesso, EventoAuditoria, ItemDespacho, LinhaDoTempoResposta } from '@/types/api'
import { formatarDataHora, formatarMoeda } from '@/utils/format'
import { agruparPorDia, ICONE_AUDITORIA, ROTULO_AUDITORIA } from '@/utils/auditoria'
import { formatarDuracao, rotuloFluxo } from '@/utils/processo'

const route = useRoute()
const router = useRouter()
const carrinho = useCarrinhoAssinatura()
const avisos = useNotificationStore()
const agora = useNow({ interval: 30_000 })

const dados = ref<LinhaDoTempoResposta | null>(null)
/** Item deste processo na fila de despacho do usuario (null: o processo nao esta na mesa dele). */
const item = ref<ItemDespacho | null>(null)
const carregando = ref(true)
const erro = ref(false)
const id = computed(() => String(route.params.id))
const noAtual = ref<string>('atual')
const painel = ref<'nenhum' | 'encaminhar' | 'mesa' | 'anotacoes'>('nenhum')
const acompanhando = ref(false)
const anotacoes = ref<AnotacaoProcesso[]>([])
const textoAnotacao = ref('')
const auth = useAuthStore()
const mesasDestino = ref<string[]>([])
const mesaEscolhida = ref('')
const prazoMesa = ref('')
const motivoMesa = ref('')
/** Quem decide a mesa de um processo: Prefeito, Secretario e Gestor de contrato (mesmo corte do backend). */
const podeMoverMesa = computed(() => auth.temAlgumPapel('PREFEITO', 'SECRETARIO', 'GESTOR_CONTRATO'))
const motivoMesaOk = computed(() => motivoMesa.value.trim().length >= 5 && motivoMesa.value.trim().length <= 500)
const acaoEscolhida = ref('')
const motivo = ref('')
const enviando = ref(false)

// ---- trilha de auditoria (carregada ao abrir o no)
const trilha = ref<EventoAuditoria[]>([])
const carregandoTrilha = ref(false)
const falhaTrilha = ref(false)
const trilhaPorDia = computed(() => agruparPorDia(trilha.value))
async function carregarTrilha() {
  carregandoTrilha.value = true
  falhaTrilha.value = false
  try {
    trilha.value = await buscarAuditoria(id.value)
  } catch {
    falhaTrilha.value = true
  } finally {
    carregandoTrilha.value = false
  }
}
watch(noAtual, (n) => {
  if (n === 'trilha') void carregarTrilha()
})
const hora = (iso: string) => new Date(iso).toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit', second: '2-digit' })
const diaExtenso = (dia: string) => new Date(`${dia}T12:00:00`).toLocaleDateString('pt-BR', { day: '2-digit', month: 'long', year: 'numeric' })

// ---- anexos
const anexos = ref<AnexoProcesso[]>([])
const entrada = ref<HTMLInputElement | null>(null)
const enviandoAnexo = ref(false)
const urlVisualizador = ref<string | null>(null)
const carregandoAnexo = ref(false)
const falhaAnexo = ref(false)
const anexoSelecionado = computed(() => anexos.value.find((a) => `a:${a.id}` === noAtual.value) ?? null)

function limparUrl() {
  if (urlVisualizador.value) URL.revokeObjectURL(urlVisualizador.value)
  urlVisualizador.value = null
}
onBeforeUnmount(limparUrl)

/** Ao escolher um anexo visualizavel, baixa o conteudo (com JWT) e mostra o Blob direto no visualizador. */
watch(anexoSelecionado, async (a) => {
  limparUrl()
  falhaAnexo.value = false
  if (!a || !a.visualizavel) return
  carregandoAnexo.value = true
  try {
    const blob = await baixarAnexo(id.value, a.id, true)
    if (anexoSelecionado.value?.id !== a.id) return   // o usuario ja escolheu outro no
    urlVisualizador.value = URL.createObjectURL(new Blob([blob], { type: a.contentType }))
  } catch {
    falhaAnexo.value = true
  } finally {
    carregandoAnexo.value = false
  }
})

async function baixarSelecionado() {
  const a = anexoSelecionado.value
  if (!a) return
  try {
    const blob = await baixarAnexo(id.value, a.id, false)
    const url = URL.createObjectURL(blob)
    const l = document.createElement('a')
    l.href = url
    l.download = a.nomeArquivo
    document.body.appendChild(l)
    l.click()
    l.remove()
    setTimeout(() => URL.revokeObjectURL(url), 10_000)
  } catch {
    avisos.erro('Não foi possível baixar o anexo.', 'Anexos')
  }
}

async function aoEscolherArquivo(e: Event) {
  const campo = e.target as HTMLInputElement
  const arq = campo.files?.[0]
  campo.value = ''
  if (!arq || enviandoAnexo.value) return
  enviandoAnexo.value = true
  try {
    const novo = await enviarAnexo(id.value, arq)
    anexos.value = [...anexos.value, novo]
    painel.value = 'nenhum'
    noAtual.value = `a:${novo.id}`
    avisos.sucesso(`Anexo "${novo.nomeArquivo}" enviado.`, 'Anexos')
  } catch (err) {
    const detalhe = err instanceof ApiError && err.status === 422 ? err.message : 'Não foi possível enviar o arquivo. Tente de novo.'
    avisos.erro(detalhe, 'Anexos')
  } finally {
    enviandoAnexo.value = false
  }
}

async function carregar() {
  carregando.value = true
  erro.value = false
  try {
    dados.value = await buscarLinhaDoTempo(id.value)
    noAtual.value = route.query.trilha ? 'trilha' : 'atual'
    anexos.value = await listarAnexos(id.value).catch(() => [])
    acompanhando.value = await estaAcompanhando(id.value).catch(() => false)
    // a fila e opcional: quem nao tem o papel de decisao (403) ou falha de rede nao derruba a tela
    item.value = await buscarFilaDespacho(100).then((f) => f.itens.find((i) => i.processoId === id.value) ?? null).catch(() => null)
  } catch {
    erro.value = true
  } finally {
    carregando.value = false
  }
}
onMounted(carregar)

const proc = computed(() => dados.value?.processo ?? null)
const etapaSelecionada = computed(() => dados.value?.etapas.find((e) => `d:${e.id}` === noAtual.value) ?? null)
const nomeArquivo = computed(() => (proc.value?.numero ?? 'processo').replace(/[^A-Za-z0-9._-]/g, '-'))

const prazo = computed(() => {
  const a = dados.value?.atual
  if (!a?.prazoFinal) return null
  const resta = (Date.parse(a.prazoFinal) - agora.value.getTime()) / 1000
  return resta >= 0 ? { atrasado: false, texto: `Vence em ${formatarDuracao(resta)}` } : { atrasado: true, texto: `Atrasado há ${formatarDuracao(-resta)}` }
})
const decorrido = computed(() => (dados.value ? Math.max(0, (agora.value.getTime() - Date.parse(dados.value.atual.desde)) / 1000) : 0))

// ---- acoes da barra
const acaoEnfileirar = computed(() => item.value?.acoes.find((a) => a.acao === 'ENFILEIRAR') ?? null)
const acoesEncaminhar = computed(() => (item.value?.acoes ?? []).filter((a) => a.acao !== 'ENFILEIRAR'))
const motivoAssinar = computed(() => {
  if (!item.value) return 'Este processo não está na sua mesa.'
  if (!acaoEnfileirar.value) return 'Assinatura não disponível nesta etapa.'
  return acaoEnfileirar.value.habilitada ? 'Enfileirar e assinar com Gov.br' : (acaoEnfileirar.value.motivoBloqueio ?? 'Bloqueado pelo Escudo de Risco.')
})
const podeAssinar = computed(() => !!acaoEnfileirar.value?.habilitada)
const podeEncaminhar = computed(() => acoesEncaminhar.value.some((a) => a.habilitada))
const exigeMotivo = computed(() => acaoEscolhida.value === 'DEVOLVER')
const motivoOk = computed(() => !exigeMotivo.value || (motivo.value.trim().length >= 5 && motivo.value.trim().length <= 500))

async function assinar() {
  const i = item.value
  if (!i || !podeAssinar.value || enviando.value) return
  enviando.value = true
  try {
    await tramitar(i.processoId, 'ENFILEIRAR')
    carrinho.adicionar({ processoId: i.processoId, numero: i.numero, assunto: i.assunto, valor: i.valor, contratoNumero: i.contrato?.numero ?? null, fornecedor: i.contrato?.fornecedor ?? null })
    // Gov.br pronto: monta o lote deste processo e leva o gestor ao login do Governo; ele volta por /govbr/callback
    if (await govBrDisponivel()) {
      const lote = await criarLoteAssinatura([i.processoId])
      const destino = await obterUrlAutorizacao(lote.id)
      guardarRetorno(route.fullPath)
      window.location.assign(destino)
      return
    }
    avisos.sucesso(`Processo ${i.numero} enfileirado para assinatura. O Gov.br não está disponível neste ambiente; a assinatura segue pelo lote.`, 'Assinatura')
    await router.push({ name: 'despachos' })
  } catch {
    avisos.erro('Não foi possível enfileirar o processo. Tente de novo.', 'Assinatura')
  } finally {
    enviando.value = false
  }
}

function abrirEncaminhar() {
  acaoEscolhida.value = acoesEncaminhar.value.find((a) => a.habilitada)?.acao ?? ''
  motivo.value = ''
  painel.value = 'encaminhar'
}

async function confirmarEncaminhar() {
  const i = item.value
  if (!i || !acaoEscolhida.value || !motivoOk.value || enviando.value) return
  enviando.value = true
  try {
    await tramitar(i.processoId, acaoEscolhida.value, motivo.value.trim() || undefined)
    painel.value = 'nenhum'
    await carregar()
  } catch {
    avisos.erro('Não foi possível encaminhar o processo. Tente de novo.', 'Encaminhar')
  } finally {
    enviando.value = false
  }
}

async function abrirMoverMesa() {
  const i = item.value
  if (!i) return
  try {
    mesasDestino.value = await buscarMesasDestino(i.processoId)
  } catch {
    avisos.erro('Não foi possível carregar as mesas de destino.', 'Mesa')
    return
  }
  mesaEscolhida.value = mesasDestino.value[0] ?? ''
  prazoMesa.value = ''
  motivoMesa.value = ''
  painel.value = 'mesa'
}

async function confirmarMoverMesa() {
  const i = item.value
  if (!i || !mesaEscolhida.value || !motivoMesaOk.value || enviando.value) return
  const dias = prazoMesa.value.trim() === '' ? null : Number(prazoMesa.value)
  if (dias !== null && (!Number.isInteger(dias) || dias < 1 || dias > 365)) {
    avisos.aviso('O prazo deve ser de 1 a 365 dias, ou vazio.', 'Mesa')
    return
  }
  enviando.value = true
  try {
    await encaminharMesa(i.processoId, mesaEscolhida.value, dias, motivoMesa.value.trim())
    painel.value = 'nenhum'
    avisos.sucesso(`Processo encaminhado para ${mesaEscolhida.value}.`, 'Mesa')
    await carregar()
  } catch (e) {
    avisos.erro(e instanceof ApiError ? e.message : 'Não foi possível encaminhar o processo.', 'Mesa')
  } finally {
    enviando.value = false
  }
}

async function alternarAcompanhamento() {
  const i = item.value
  const pid = i?.processoId ?? id.value
  try {
    acompanhando.value = (await definirAcompanhamento(pid, !acompanhando.value)).acompanhando
  } catch {
    avisos.erro('Não foi possível mudar o acompanhamento.', 'Acompanhar')
  }
}

async function abrirAnotacoes() {
  try {
    anotacoes.value = await listarAnotacoes(id.value)
  } catch {
    avisos.erro('Não foi possível carregar as anotações.', 'Anotações')
    return
  }
  textoAnotacao.value = ''
  painel.value = 'anotacoes'
}

async function salvarAnotacao() {
  const t = textoAnotacao.value.trim()
  if (!t || enviando.value) return
  enviando.value = true
  try {
    await anotarProcesso(id.value, t)
    anotacoes.value = await listarAnotacoes(id.value)
    textoAnotacao.value = ''
  } catch (e) {
    avisos.erro(e instanceof ApiError ? e.message : 'Não foi possível salvar a anotação.', 'Anotações')
  } finally {
    enviando.value = false
  }
}

const dt = (iso: string) => formatarDataHora(iso)
</script>

<template>
  <div class="flex min-h-0 flex-1 flex-col md:h-dvh">
    <div v-if="carregando" class="p-4" aria-busy="true">
      <div class="h-10 animate-pulse bg-slate-200 dark:bg-slate-800" />
      <div class="mt-3 h-64 animate-pulse bg-slate-200 dark:bg-slate-800" />
    </div>

    <div v-else-if="erro || !dados || !proc" class="m-4 border border-slate-300 p-6 text-center dark:border-slate-700">
      <h1 class="titulo-secao">Processo não encontrado</h1>
      <p class="mt-2 text-sm text-slate-600 dark:text-slate-400">Ele não existe ou não pertence a este município.</p>
      <div class="mt-4 flex justify-center gap-2">
        <button type="button" class="botao-primario" @click="carregar">Tentar novamente</button>
        <RouterLink :to="{ name: 'processos' }" class="botao-vidro">Voltar aos processos</RouterLink>
      </div>
    </div>

    <template v-else>
      <!-- cabecalho do processo -->
      <header class="flex flex-wrap items-center gap-x-4 gap-y-1 border-b border-slate-300 bg-white px-4 py-2 dark:border-slate-800 dark:bg-slate-900">
        <RouterLink :to="{ name: 'processos' }" class="text-xs font-semibold uppercase tracking-wider text-slate-500 hover:underline dark:text-slate-400">← Processos</RouterLink>
        <h1 class="min-w-0 flex-1 truncate text-sm font-semibold text-slate-900 dark:text-slate-100">
          <span class="id-mono mr-1">{{ proc.numero }}</span> <span class="font-normal text-slate-600 dark:text-slate-400">· {{ proc.assunto }}</span>
        </h1>
        <span v-if="proc.prioridade === 'VIP'" class="text-xs font-semibold uppercase tracking-wider text-primary">VIP</span>
        <PontoStatus :tom="prazo?.atrasado ? 'travado' : 'andamento'" :texto="rotuloFluxo(proc.statusAtual)" />
        <span v-if="prazo" class="badge" :class="prazo.atrasado ? 'badge-critico' : 'badge-neutro'">{{ prazo.texto }}</span>
      </header>

      <div class="grid min-h-0 flex-1 grid-rows-[auto_1fr] md:grid-cols-[30%_1fr] md:grid-rows-1">
        <!-- ============ ESQUERDA: arvore do processo ============ -->
        <nav class="max-h-64 overflow-y-auto border-b border-slate-300 bg-slate-50 md:max-h-none md:border-b-0 md:border-r dark:border-slate-800 dark:bg-slate-950" aria-label="Árvore do processo">
          <p class="border-b border-slate-300 px-3 py-2 text-xs font-semibold uppercase tracking-wider text-slate-600 dark:border-slate-800 dark:text-slate-400">Árvore do processo</p>

          <ul class="text-sm">
            <li>
              <p class="px-3 pt-3 text-xs font-semibold uppercase tracking-wider text-slate-500 dark:text-slate-500">▾ Capa</p>
              <button type="button" class="no" :class="{ 'no-ativo': noAtual === 'capa' }" @click="noAtual = 'capa'">
                <span class="no-ic" aria-hidden="true">▤</span><span class="truncate">Capa do processo</span>
              </button>
            </li>

            <li>
              <p class="px-3 pt-3 text-xs font-semibold uppercase tracking-wider text-slate-500 dark:text-slate-500">▾ Despachos ({{ dados.etapas.length }})</p>
              <button v-for="(e, n) in dados.etapas" :key="e.id" type="button" class="no" :class="{ 'no-ativo': noAtual === `d:${e.id}` }" @click="noAtual = `d:${e.id}`">
                <span class="no-ic tabular-nums" aria-hidden="true">{{ String(n + 1).padStart(2, '0') }}</span>
                <span class="min-w-0">
                  <span class="block truncate">{{ rotuloFluxo(e.acao) }} · {{ rotuloFluxo(e.mesa) }}</span>
                  <span class="block truncate text-xs font-normal text-slate-500 dark:text-slate-400">{{ e.atorNome ?? 'Sistema' }} · {{ dt(e.despachadoEm) }}</span>
                </span>
              </button>
              <button type="button" class="no" :class="{ 'no-ativo': noAtual === 'atual' }" @click="noAtual = 'atual'">
                <span class="no-ic" :class="prazo?.atrasado ? 'text-red-700 dark:text-red-400' : 'text-orange-600'" aria-hidden="true">●</span>
                <span class="min-w-0">
                  <span class="block truncate font-semibold">Atual: {{ rotuloFluxo(dados.atual.mesa) }}</span>
                  <span class="block truncate text-xs font-normal text-slate-500 dark:text-slate-400">desde {{ dt(dados.atual.desde) }}</span>
                </span>
              </button>
            </li>

            <li>
              <p class="px-3 pt-3 text-xs font-semibold uppercase tracking-wider text-slate-500 dark:text-slate-500">▾ Auditoria</p>
              <button type="button" class="no" :class="{ 'no-ativo': noAtual === 'trilha' }" @click="((noAtual = 'trilha'), (painel = 'nenhum'))">
                <svg viewBox="0 0 20 20" class="h-4 w-5 shrink-0 text-slate-500" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path :d="ICONE_AUDITORIA.OUTRO" /></svg>
                <span class="truncate">Trilha de Auditoria</span>
              </button>
            </li>

            <li>
              <p class="px-3 pt-3 text-xs font-semibold uppercase tracking-wider text-slate-500 dark:text-slate-500">▾ Anexos ({{ anexos.length }})</p>
              <p v-if="!anexos.length" class="px-3 py-2 text-xs text-slate-500 dark:text-slate-400">Nenhum anexo neste processo.</p>
              <button v-for="a in anexos" :key="a.id" type="button" class="no" :class="{ 'no-ativo': noAtual === `a:${a.id}` }" @click="((noAtual = `a:${a.id}`), (painel = 'nenhum'))">
                <span class="no-ic" aria-hidden="true">{{ a.visualizavel ? '▣' : '▤' }}</span>
                <span class="min-w-0">
                  <span class="block truncate">{{ a.nomeArquivo }}</span>
                  <span class="block truncate text-xs font-normal text-slate-500 dark:text-slate-400">{{ formatarTamanho(a.tamanhoBytes) }} · {{ dt(a.criadoEm) }}</span>
                </span>
              </button>
            </li>
          </ul>
        </nav>

        <!-- ============ DIREITA: visualizador ============ -->
        <section class="flex min-h-0 min-w-0 flex-col" aria-label="Visualizador">
          <!-- barra de ferramentas: tudo a vista, sem menu de tres pontinhos -->
          <div class="barra-vidro sticky top-0 z-10 flex flex-wrap border-b border-slate-300 dark:border-slate-800" role="toolbar" aria-label="Ações do processo">
            <button type="button" class="btn-tool" :disabled="!podeAssinar || enviando" :title="motivoAssinar" @click="assinar">
              <svg viewBox="0 0 20 20" class="h-4 w-4" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3 16l1-4 8-8 3 3-8 8zM11 5l3 3M3 18h14" /></svg>
              Assinar (Gov.br)
            </button>
            <button type="button" class="btn-tool" :disabled="!podeEncaminhar || enviando" :title="podeEncaminhar ? 'Encaminhar ou devolver o processo' : 'Nenhum encaminhamento disponível para você neste processo.'" @click="abrirEncaminhar">
              <svg viewBox="0 0 20 20" class="h-4 w-4" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3 10h13M11 5l5 5-5 5" /></svg>
              Encaminhar
            </button>
            <button type="button" class="btn-tool" :aria-pressed="acompanhando" :title="acompanhando ? 'Você recebe os andamentos deste processo. Clique para deixar de acompanhar.' : 'Acompanhar: marcar para ver este processo na sua lista.'" @click="alternarAcompanhamento">
              <svg viewBox="0 0 20 20" class="h-4 w-4" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M10 4c4.5 0 7 4.5 7 6s-2.5 6-7 6-7-4.5-7-6 2.5-6 7-6zM10 8a2 2 0 1 0 0 4 2 2 0 0 0 0-4z" /></svg>
              {{ acompanhando ? 'Acompanhando' : 'Acompanhar' }}
            </button>
            <button type="button" class="btn-tool" title="Anotações internas do processo (não saem no PDF)" @click="abrirAnotacoes">
              <svg viewBox="0 0 20 20" class="h-4 w-4" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 3h12v14H4zM7 7h6M7 10h6M7 13h4" /></svg>
              Anotações
            </button>
            <button v-if="podeMoverMesa" type="button" class="btn-tool" :disabled="enviando" title="Mover o processo para outra mesa, sem mudar o status. Fica registrado no histórico." @click="abrirMoverMesa">
              <svg viewBox="0 0 20 20" class="h-4 w-4" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 6h8M9 3l3 3-3 3M16 14H8M11 11l-3 3 3 3" /></svg>
              Mover de mesa
            </button>
            <BotaoExportarPdf compacto icone="escudo" rotulo="Dossiê TCE" :rota="`/api/v1/processos/${encodeURIComponent(id)}/dossie-tce`" :nome-padrao="`dossie-tce-processo-${nomeArquivo}.pdf`" />
            <BotaoExportarPdf compacto rotulo="Exportar PDF" :rota="`/api/v1/processos/${encodeURIComponent(id)}/exportar`" :nome-padrao="`processo-${nomeArquivo}.pdf`" />
            <input ref="entrada" type="file" class="hidden" accept=".pdf,.png,.jpg,.jpeg,.txt,.docx,.xlsx" aria-label="Escolher arquivo para anexar" @change="aoEscolherArquivo" />
            <button type="button" class="btn-tool" :disabled="enviandoAnexo" title="Anexar PDF, imagem, TXT, DOCX ou XLSX (até 10 MB)" @click="entrada?.click()">
              <svg viewBox="0 0 20 20" class="h-4 w-4" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M15.5 9.5l-5.8 5.8a3.5 3.5 0 0 1-5-5l6.4-6.4a2.4 2.4 0 0 1 3.4 3.4l-6.4 6.4a1.2 1.2 0 0 1-1.7-1.7l5.8-5.8" /></svg>
              {{ enviandoAnexo ? 'Enviando…' : 'Anexar arquivo' }}
            </button>
          </div>

          <div class="min-h-0 flex-1 bg-white dark:bg-slate-950" :class="anexoSelecionado && painel === 'nenhum' ? 'flex flex-col overflow-hidden' : 'overflow-y-auto p-5'">
            <!-- painel de encaminhamento (substitui o conteudo ate concluir) -->
            <form v-if="painel === 'encaminhar'" class="max-w-xl" @submit.prevent="confirmarEncaminhar">
              <h2 class="titulo-secao">Encaminhar processo</h2>
              <fieldset class="mt-3 border border-slate-300 dark:border-slate-700">
                <legend class="sr-only">Ação</legend>
                <label v-for="a in acoesEncaminhar" :key="a.acao" class="flex cursor-pointer items-start gap-2 border-b border-slate-200 p-2 text-sm last:border-b-0 dark:border-slate-800" :class="{ 'opacity-50': !a.habilitada }">
                  <input v-model="acaoEscolhida" type="radio" name="acao" :value="a.acao" :disabled="!a.habilitada" class="mt-1" />
                  <span>
                    <span class="font-semibold">{{ rotuloFluxo(a.acao) }}</span>
                    <span class="text-slate-600 dark:text-slate-400"> → {{ rotuloFluxo(a.proximoStatus) }}</span>
                    <span v-if="!a.habilitada" class="block text-xs text-slate-500">{{ a.motivoBloqueio }}</span>
                  </span>
                </label>
              </fieldset>
              <label class="mt-3 block text-sm font-semibold">
                {{ exigeMotivo ? 'Motivo (obrigatório, vai para o histórico)' : 'Observação (opcional)' }}
                <textarea v-model="motivo" rows="4" maxlength="500" class="campo mt-1 !min-h-0 py-2 font-normal" :required="exigeMotivo" />
              </label>
              <div class="mt-3 flex gap-2">
                <button type="submit" class="botao-primario" :disabled="!acaoEscolhida || !motivoOk || enviando">Confirmar</button>
                <button type="button" class="botao-vidro" @click="painel = 'nenhum'">Cancelar</button>
              </div>
            </form>

            <!-- mover de mesa: sem mudar o status; motivo e prazo ficam no historico -->
            <form v-else-if="painel === 'mesa'" class="max-w-xl" @submit.prevent="confirmarMoverMesa">
              <h2 class="titulo-secao">Mover de mesa</h2>
              <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">O status não muda. Só a mesa responsável e o prazo da mesa.</p>
              <label class="mt-4 block text-sm font-semibold">
                Mesa de destino
                <select v-model="mesaEscolhida" class="campo mt-1" required>
                  <option v-for="m in mesasDestino" :key="m" :value="m">{{ m }}</option>
                </select>
              </label>
              <label class="mt-3 block text-sm font-semibold">
                Prazo nesta mesa, em dias (opcional)
                <input v-model="prazoMesa" type="number" min="1" max="365" class="campo mt-1" placeholder="Ex.: 5" />
              </label>
              <label class="mt-3 block text-sm font-semibold">
                Motivo (obrigatório, vai para o histórico)
                <textarea v-model="motivoMesa" rows="3" maxlength="500" class="campo mt-1 !min-h-0 py-2 font-normal" required />
              </label>
              <div class="mt-4 flex gap-2">
                <button type="submit" class="botao-primario" :disabled="!mesaEscolhida || !motivoMesaOk || enviando">Confirmar</button>
                <button type="button" class="botao-vidro" @click="painel = 'nenhum'">Cancelar</button>
              </div>
            </form>

            <!-- anotacoes internas: append-only; nao saem no PDF -->
            <section v-else-if="painel === 'anotacoes'" class="max-w-2xl" aria-label="Anotações internas">
              <h2 class="titulo-secao">Anotações internas</h2>
              <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">Registro interno, com autor e data. Não é despacho e não sai no PDF. Não pode ser editada nem apagada.</p>
              <ul v-if="anotacoes.length" class="mt-4 divide-y divide-slate-200 dark:divide-slate-800">
                <li v-for="a in anotacoes" :key="a.id" class="py-3">
                  <p class="whitespace-pre-line text-sm text-slate-900 dark:text-slate-100">{{ a.texto }}</p>
                  <p class="mt-1 text-xs text-slate-500">{{ a.autorEmail }} · {{ dt(a.criadoEm) }}</p>
                </li>
              </ul>
              <p v-else class="mt-4 text-sm text-slate-500">Nenhuma anotação ainda.</p>
              <form class="mt-4" @submit.prevent="salvarAnotacao">
                <label class="block text-sm font-semibold">
                  Nova anotação
                  <textarea v-model="textoAnotacao" rows="3" maxlength="1000" class="campo mt-1 !min-h-0 py-2 font-normal" />
                </label>
                <div class="mt-3 flex gap-2">
                  <button type="submit" class="botao-primario" :disabled="!textoAnotacao.trim() || enviando">Registrar</button>
                  <button type="button" class="botao-vidro" @click="painel = 'nenhum'">Fechar</button>
                </div>
              </form>
            </section>

            <!-- anexo: PDF/imagem direto no visualizador -->
            <template v-else-if="anexoSelecionado">
              <div class="flex flex-wrap items-center gap-x-3 border-b border-slate-300 px-3 py-1.5 text-xs dark:border-slate-800">
                <span class="min-w-0 flex-1 truncate font-semibold">{{ anexoSelecionado.nomeArquivo }}</span>
                <span class="text-slate-500 dark:text-slate-400">{{ formatarTamanho(anexoSelecionado.tamanhoBytes) }} · enviado por {{ anexoSelecionado.enviadoPor ?? 'sistema' }}</span>
                <span class="id-mono" :title="`SHA-256 ${anexoSelecionado.hashSha256}`">sha256 {{ anexoSelecionado.hashSha256.slice(0, 12) }}…</span>
                <button type="button" class="font-semibold uppercase tracking-wider hover:underline" @click="baixarSelecionado">Baixar</button>
              </div>
              <p v-if="carregandoAnexo" class="p-5 text-sm text-slate-600 dark:text-slate-400" aria-busy="true">Carregando documento…</p>
              <p v-else-if="falhaAnexo" class="p-5 text-sm text-red-800 dark:text-red-300">Não foi possível carregar o documento. Use Baixar.</p>
              <iframe v-else-if="urlVisualizador && anexoSelecionado.contentType === 'application/pdf'" :src="urlVisualizador" :title="anexoSelecionado.nomeArquivo" class="min-h-0 w-full flex-1 border-0" />
              <div v-else-if="urlVisualizador" class="min-h-0 flex-1 overflow-auto bg-slate-100 p-4 dark:bg-slate-900">
                <img :src="urlVisualizador" :alt="anexoSelecionado.nomeArquivo" class="mx-auto max-w-full" />
              </div>
              <p v-else class="p-5 text-sm text-slate-600 dark:text-slate-400">Este tipo de arquivo não tem pré-visualização. Use Baixar para abri-lo.</p>
            </template>

            <!-- trilha de auditoria: timeline vertical -->
            <div v-else-if="noAtual === 'trilha'">
              <h2 class="titulo-secao">Trilha de Auditoria</h2>
              <p class="mt-1 max-w-2xl text-xs text-slate-500 dark:text-slate-400">Registro inalterável: nada aqui pode ser editado ou apagado, nem pelo sistema.</p>
              <p v-if="carregandoTrilha" class="mt-4 text-sm text-slate-600 dark:text-slate-400" aria-busy="true">Carregando…</p>
              <p v-else-if="falhaTrilha" class="mt-4 text-sm text-red-800 dark:text-red-300">Não foi possível carregar a trilha. <button type="button" class="font-semibold underline" @click="carregarTrilha">Tentar de novo</button></p>
              <p v-else-if="!trilha.length" class="mt-4 text-sm text-slate-600 dark:text-slate-400">Nenhum evento registrado para este processo.</p>
              <div v-else class="mt-4 max-w-3xl">
                <section v-for="g in trilhaPorDia" :key="g.dia" class="mb-4">
                  <h3 class="rotulo-secao mb-2">{{ diaExtenso(g.dia) }}</h3>
                  <ol class="relative ml-3 border-l border-slate-300 dark:border-slate-700">
                    <li v-for="e in g.eventos" :key="e.id" class="relative pb-4 pl-6 last:pb-0">
                      <span class="absolute -left-3 top-0 flex h-6 w-6 items-center justify-center border border-slate-300 bg-white text-slate-700 dark:border-slate-600 dark:bg-slate-900 dark:text-slate-200" aria-hidden="true">
                        <svg viewBox="0 0 20 20" class="h-3.5 w-3.5" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path :d="ICONE_AUDITORIA[e.categoria] ?? ICONE_AUDITORIA.OUTRO" /></svg>
                      </span>
                      <p class="flex flex-wrap items-baseline gap-x-2 text-sm">
                        <span class="font-semibold">{{ e.descricao }}</span>
                        <span class="text-xs uppercase tracking-wider text-slate-500 dark:text-slate-400">{{ ROTULO_AUDITORIA[e.categoria] ?? ROTULO_AUDITORIA.OUTRO }}</span>
                        <time class="ml-auto text-xs tabular-nums text-slate-500 dark:text-slate-400" :datetime="e.dataHora">{{ hora(e.dataHora) }}</time>
                      </p>
                      <p v-if="e.detalhe" class="mt-0.5 break-words text-sm text-slate-700 dark:text-slate-300">{{ e.detalhe }}</p>
                      <p class="mt-0.5 text-xs text-slate-500 dark:text-slate-400">{{ e.usuarioEmail ?? 'Sistema' }}</p>
                    </li>
                  </ol>
                </section>
              </div>
            </div>

            <!-- capa -->
            <div v-else-if="noAtual === 'capa'">
              <h2 class="titulo-secao">Capa do processo</h2>
              <dl class="mt-3 grid max-w-3xl grid-cols-[10rem_minmax(0,1fr)] border border-slate-300 text-sm dark:border-slate-700">
                <template v-for="[rot, val] in ([
                  ['Número', proc.numero], ['Tipo', rotuloFluxo(proc.tipo)], ['Assunto', proc.assunto],
                  ['Prioridade', proc.prioridade === 'VIP' ? 'VIP' : 'Normal'], ['Situação', rotuloFluxo(proc.statusAtual)],
                  ['Mesa atual', rotuloFluxo(proc.mesaAtual)], ['Na mesa desde', dt(proc.entrouNaMesaEm)],
                  ['Prazo final', proc.prazoFinal ? dt(proc.prazoFinal) : 'Sem prazo'],
                  ...(item?.contrato ? [['Contrato', `${item.contrato.numero} · ${item.contrato.fornecedor}`], ['Secretaria', item.contrato.secretaria]] : []),
                  ...(item?.valor != null ? [['Valor', formatarMoeda(item.valor)]] : []),
                ] as [string, string][])" :key="rot">
                  <dt class="border-b border-r border-slate-300 bg-slate-100 p-1.5 text-xs font-semibold uppercase tracking-wider text-slate-600 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-300">{{ rot }}</dt>
                  <dd class="border-b border-slate-300 p-1.5 tabular-nums dark:border-slate-700">{{ val }}</dd>
                </template>
              </dl>
            </div>

            <!-- um despacho anterior -->
            <div v-else-if="etapaSelecionada">
              <h2 class="titulo-secao">Despacho · {{ rotuloFluxo(etapaSelecionada.acao) }}</h2>
              <dl class="mt-3 grid max-w-3xl grid-cols-[10rem_minmax(0,1fr)] border border-slate-300 text-sm dark:border-slate-700">
                <template v-for="[rot, val] in ([
                  ['Mesa de origem', rotuloFluxo(etapaSelecionada.mesa)], ['Situação anterior', rotuloFluxo(etapaSelecionada.status)],
                  ['Ação', rotuloFluxo(etapaSelecionada.acao)], ['Responsável', etapaSelecionada.atorNome ?? 'Sistema'],
                  ['Despachado em', dt(etapaSelecionada.despachadoEm)], ['Tempo na mesa', formatarDuracao(etapaSelecionada.tempoNaMesaSegundos)],
                  ['Encaminhado para', `${rotuloFluxo(etapaSelecionada.proximaMesa)} (${rotuloFluxo(etapaSelecionada.proximoStatus)})`],
                ] as [string, string][])" :key="rot">
                  <dt class="border-b border-r border-slate-300 bg-slate-100 p-1.5 text-xs font-semibold uppercase tracking-wider text-slate-600 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-300">{{ rot }}</dt>
                  <dd class="border-b border-slate-300 p-1.5 tabular-nums dark:border-slate-700">{{ val }}</dd>
                </template>
              </dl>
            </div>

            <!-- etapa atual: onde decidir -->
            <div v-else>
              <h2 class="titulo-secao">Etapa atual · {{ rotuloFluxo(dados.atual.mesa) }}</h2>
              <dl class="mt-3 grid max-w-3xl grid-cols-[10rem_minmax(0,1fr)] border border-slate-300 text-sm dark:border-slate-700">
                <template v-for="[rot, val] in ([
                  ['Situação', rotuloFluxo(dados.atual.status)], ['Na mesa desde', dt(dados.atual.desde)],
                  ['Tempo parado', formatarDuracao(decorrido)], ['Prazo', prazo ? prazo.texto : 'Sem prazo'],
                ] as [string, string][])" :key="rot">
                  <dt class="border-b border-r border-slate-300 bg-slate-100 p-1.5 text-xs font-semibold uppercase tracking-wider text-slate-600 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-300">{{ rot }}</dt>
                  <dd class="border-b border-slate-300 p-1.5" :class="rot === 'Prazo' && prazo?.atrasado ? 'font-semibold text-red-800 dark:text-red-300' : ''">{{ val }}</dd>
                </template>
              </dl>

              <div v-if="item && item.risco.achados.length" class="mt-4 max-w-3xl">
                <h3 class="rotulo-secao">Escudo de Risco</h3>
                <ul class="mt-1 border border-slate-300 dark:border-slate-700">
                  <li v-for="a in item.risco.achados" :key="a.regra" class="border-b border-l-4 border-slate-200 p-2 text-sm last:border-b-0 dark:border-slate-800" :class="a.nivel === 'VERMELHO' ? '!border-l-red-700' : '!border-l-orange-600'">
                    <p class="font-semibold">{{ a.titulo }}</p>
                    <p class="text-slate-700 dark:text-slate-300">{{ a.detalhe }}</p>
                    <p class="text-xs text-slate-500 dark:text-slate-400">{{ a.fundamento }}</p>
                  </li>
                </ul>
              </div>
              <p v-else-if="!item" class="mt-4 max-w-3xl text-sm text-slate-600 dark:text-slate-400">Este processo não está na sua mesa de decisão; as ações de assinatura e encaminhamento ficam desabilitadas.</p>
            </div>
          </div>
        </section>
      </div>
    </template>
  </div>
</template>

<style scoped>
.no {
  @apply flex w-full items-center gap-2 border-l-2 border-transparent px-3 py-1.5 text-left text-sm text-slate-800 hover:bg-slate-200 dark:text-slate-200 dark:hover:bg-slate-800;
}
.no-ativo {
  @apply !border-slate-900 bg-white font-semibold dark:!border-slate-100 dark:bg-slate-900;
}
.no-ic {
  @apply w-5 shrink-0 text-center text-xs text-slate-500 dark:text-slate-400;
}
</style>
