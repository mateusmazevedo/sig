<script setup lang="ts">
/**
 * Modo Despacho: o gestor decide processo a processo, um card por vez.
 *  - arrastar para a DIREITA = ENFILEIRAR para assinatura (so se o Escudo de Risco liberar);
 *  - arrastar para a ESQUERDA = DEVOLVER, com motivo por escrito (obrigatorio, vai para o historico).
 * Os botoes fazem o mesmo, para teclado e computador. O gesto usa useSwipe, que so reconhece toque.
 */
import { computed, onUnmounted, ref, watch } from 'vue'
import { useMediaQuery, useSwipe } from '@vueuse/core'
import { useRoute } from 'vue-router'
import BarraCarrinho from '@/components/despacho/BarraCarrinho.vue'
import LoteAssinatura from '@/components/despacho/LoteAssinatura.vue'
import CartaoDespacho from '@/components/processo/CartaoDespacho.vue'
import LinhaDoTempo from '@/components/processo/LinhaDoTempo.vue'
import { useTheme } from '@/composables/useTheme'
import { buscarFilaDespacho } from '@/services/despachoService'
import { buscarLinhaDoTempo, tramitar } from '@/services/processoService'
import { useCarrinhoAssinatura } from '@/stores/carrinhoAssinatura'
import type { FilaDespacho, ItemDespacho, LinhaDoTempoResposta } from '@/types/api'

/** Distancia (px) a partir da qual o gesto vira decisao ao soltar. */
const LIMIAR_DECISAO = 110
const MOTIVO_MIN = 5
const MOTIVO_MAX = 500

const route = useRoute()
const { tema } = useTheme()
const carrinho = useCarrinhoAssinatura()
const loteAberto = ref(false)

const fila = ref<FilaDespacho | null>(null)
const carregando = ref(true)
const erroCarga = ref(false)
const enviando = ref(false)
const mensagem = ref<{ tipo: 'ok' | 'aviso' | 'erro'; texto: string } | null>(null)

// Resistencia: acao barrada (ex.: Escudo VERMELHO) vira "borrachao": o card quase nao sai do lugar
const RESISTENCIA_MAX = 60    // px: teto assintotico do deslocamento quando a acao esta barrada
const RESISTENCIA_TAXA = 0.18 // inclinacao no inicio: quanto o card ainda acompanha o dedo

// Gesto. useSwipe acompanha o dedo: onSwipeStart dispara no toque; lengthX = deslocamento desde o toque (positivo = esquerda).
// A decisao fica no touchend do contêiner (ordem de listeners do DOM nao e garantida entre useSwipe e o template).
const tocando = ref(false)
const saida = ref<number | null>(null)     // deslocamento final ao decidir (o card sai da tela)
const tremer = ref(false)
const elemento = ref<HTMLElement | null>(null)
const { lengthX } = useSwipe(elemento, {
  threshold: 24,                            // a partir daqui o gesto e "de arrasto"; a decisao e pela distancia
  passive: true,
  onSwipeStart: () => { tocando.value = true },
})

/** Distancia do dedo para a direita (positiva = enfileirar; negativa = devolver). */
const distancia = computed(() => (tocando.value ? -lengthX.value : 0))

function resistir(x: number, barrado: boolean) {
  if (!barrado) return x
  const ax = RESISTENCIA_TAXA * Math.abs(x)
  return Math.sign(x) * (ax / (ax / RESISTENCIA_MAX + 1))
}

const acaoEnfileirar = computed(() => (atual.value ? acaoHabilitada(atual.value, 'ENFILEIRAR') : null))
const acaoDevolver = computed(() => (atual.value ? acaoHabilitada(atual.value, 'DEVOLVER') : null))
const bloqueadoDireita = computed(() => !acaoEnfileirar.value?.habilitada)
const bloqueadoEsquerda = computed(() => !acaoDevolver.value?.habilitada)

/** O que o card mostra: posicao do arrasto ja com a resistencia da acao barrada. */
const arrasto = computed(() => {
  if (saida.value !== null) return saida.value
  const d = distancia.value
  return resistir(d, d > 0 ? bloqueadoDireita.value : bloqueadoEsquerda.value)
})

/** Forca do gesto, de -1 (devolver) a 1 (enfileirar), proporcional a distancia percorrida. */
const progresso = computed(() => Math.min(Math.max(distancia.value / LIMIAR_DECISAO, -1), 1))

let fimDoTremor: number | undefined

/** Liga o tremor do contêiner por 480 ms (a animacao CSS cuida do movimento). */
function dispararTremor() {
  window.clearTimeout(fimDoTremor)
  tremer.value = true
  fimDoTremor = window.setTimeout(() => { tremer.value = false }, 480)
}

/** Soltar o dedo sem decidir: o card volta sozinho (a classe de transicao cuida do quique). */
function encerrarToque() {
  tocando.value = false
}

// Modal de devolucao
const modalAberto = ref(false)
const motivo = ref('')
const motivoValido = computed(() => motivo.value.trim().length >= MOTIVO_MIN)

const itens = computed<ItemDespacho[]>(() => fila.value?.itens ?? [])
const atual = computed<ItemDespacho | undefined>(() => itens.value[0])

// Historico do processo em evidencia: so no desktop (no celular o historico nao aparece, nao faz sentido gastar a chamada).
// Quando o card muda, a resposta de um processo anterior e descartada: so vale a da versao atual.
const ehDesktop = useMediaQuery('(min-width: 1024px)')
const linha = ref<LinhaDoTempoResposta | null>(null)
const linhaErro = ref(false)
let versaoLinha = 0

watch(
  [() => atual.value?.processoId, ehDesktop],
  async ([processoId, desktop]) => {
    const versao = ++versaoLinha
    linha.value = null
    linhaErro.value = false
    if (!processoId || !desktop) return
    try {
      const dados = await buscarLinhaDoTempo(processoId)
      if (versao === versaoLinha) linha.value = dados
    } catch {
      if (versao === versaoLinha) linhaErro.value = true
    }
  },
  { immediate: true },
)

/** Vindo do Radar de Contratos (?processo=<id>): o processo pedido passa a ser o card em evidencia, se estiver na fila. */
function focarProcessoDaUrl() {
  const alvo = typeof route.query.processo === 'string' ? route.query.processo : null
  const f = fila.value
  if (!alvo || !f) return
  const i = f.itens.findIndex((x) => x.processoId === alvo)
  if (i > 0) fila.value = { ...f, itens: [f.itens[i]!, ...f.itens.slice(0, i), ...f.itens.slice(i + 1)] }
}

async function carregar() {
  carregando.value = true
  erroCarga.value = false
  try {
    fila.value = await buscarFilaDespacho(20)
    focarProcessoDaUrl()
  } catch {
    erroCarga.value = true
  } finally {
    carregando.value = false
  }
}
carregar()

function acaoHabilitada(item: ItemDespacho, acao: 'ENFILEIRAR' | 'DEVOLVER') {
  return item.acoes.find((a) => a.acao === acao) ?? null
}

/** Tira o card da fila com a animacao de saida, sem esperar a resposta para deixar a tela lenta. */
function removerAtual(direcao: 1 | -1) {
  saida.value = direcao * 520
  window.setTimeout(() => {
    fila.value = fila.value && {
      total: Math.max(fila.value.total - 1, 0),
      itens: fila.value.itens.slice(1),
    }
    saida.value = null
  }, 260)
}

function avisar(tipo: 'ok' | 'aviso' | 'erro', texto: string) {
  mensagem.value = { tipo, texto }
  window.setTimeout(() => {
    if (mensagem.value?.texto === texto) mensagem.value = null
  }, 4000)
}

function decidirPeloGesto() {
  // le a distancia ANTES de encerrar o toque: encerrar zera o arrasto
  const d = distancia.value
  encerrarToque()
  if (!atual.value || enviando.value) return
  if (d >= LIMIAR_DECISAO) {
    if (bloqueadoDireita.value) travarEnfileirar()
    else enfileirar()
  } else if (d <= -LIMIAR_DECISAO) {
    if (bloqueadoEsquerda.value) avisar('aviso', acaoDevolver.value?.motivoBloqueio ?? 'Este processo não pode ser devolvido agora.')
    else abrirDevolucao()
  } else if (d >= 12 && bloqueadoDireita.value) {
    travarEnfileirar()    // soltou no meio do caminho: o card tambem recusa, com o tremor
  }
}

/** Enfileirar barrado: o card treme e o motivo do Escudo fica visivel. */
function travarEnfileirar() {
  dispararTremor()
  avisar('aviso', acaoEnfileirar.value?.motivoBloqueio ?? 'Bloqueado pelo Escudo de Risco.')
}

async function enfileirar() {
  const item = atual.value
  if (!item || enviando.value) return
  if (!acaoEnfileirar.value?.habilitada) {
    travarEnfileirar()
    return
  }
  enviando.value = true
  try {
    await tramitar(item.processoId, 'ENFILEIRAR')
    carrinho.adicionar({
      processoId: item.processoId,
      numero: item.numero,
      assunto: item.assunto,
      valor: item.valor,
      contratoNumero: item.contrato?.numero ?? null,
      fornecedor: item.contrato?.fornecedor ?? null,
    })
    removerAtual(1)
    avisar('ok', `Processo ${item.numero} enfileirado para assinatura.`)
  } catch {
    avisar('erro', 'Não foi possível registrar a decisão. Tente de novo.')
  } finally {
    enviando.value = false
  }
}

function abrirDevolucao() {
  const item = atual.value
  if (!item) return
  if (!acaoDevolver.value?.habilitada) {
    avisar('aviso', acaoDevolver.value?.motivoBloqueio ?? 'Este processo não pode ser devolvido agora.')
    return
  }
  motivo.value = ''
  modalAberto.value = true
}

async function confirmarDevolucao() {
  const item = atual.value
  if (!item || !motivoValido.value || enviando.value) return
  enviando.value = true
  try {
    await tramitar(item.processoId, 'DEVOLVER', motivo.value.trim())
    modalAberto.value = false
    removerAtual(-1)
    avisar('ok', `Processo ${item.numero} devolvido à elaboração.`)
  } catch {
    avisar('erro', 'Não foi possível devolver o processo. Tente de novo.')
  } finally {
    enviando.value = false
  }
}

watch(modalAberto, (aberto) => {
  if (aberto) window.setTimeout(() => document.getElementById('motivo-devolucao')?.focus(), 50)
})

onUnmounted(() => {
  saida.value = null
  tremer.value = false
  window.clearTimeout(fimDoTremor)
})
</script>

<template>
  <div class="relative flex min-h-dvh flex-col overflow-x-clip">
    <!-- com a barra do carrinho aberta, o miolo reserva o espaco dela: os botoes nunca ficam por baixo -->
    <main
      class="relative mx-auto flex w-full max-w-md flex-1 flex-col px-4 pt-6 lg:max-w-7xl lg:px-8 lg:pt-3"
      :style="{ paddingBottom: carrinho.quantidade > 0 ? 'calc(env(safe-area-inset-bottom) + 7.5rem)' : 'calc(env(safe-area-inset-bottom) + 2rem)' }"
    >
      <p v-if="tema?.nome" class="mb-4 text-center lg:mb-2 text-xs font-medium uppercase tracking-[0.16em] text-slate-500 dark:text-slate-400">
        {{ tema.nome }}
        <span v-if="fila && fila.total > 0"> · {{ fila.total }} aguardando você</span>
      </p>

      <div v-if="carregando" class="mx-auto h-[460px] w-full animate-pulse rounded-3xl bg-slate-200 dark:bg-slate-800" aria-busy="true" />

      <div v-else-if="erroCarga" class="cartao text-center">
        <h1 class="titulo-secao">Não foi possível carregar a fila</h1>
        <button type="button" class="botao-primario mt-6" @click="carregar">Tentar novamente</button>
      </div>

      <div v-else-if="!atual" class="vidro mx-auto w-full max-w-md rounded-3xl p-8 text-center">
        <p class="text-lg font-semibold text-slate-900 dark:text-slate-100">Nada aguardando você</p>
        <p class="mt-2 text-sm text-slate-600 dark:text-slate-400">Quando um processo chegar à sua mesa, ele aparece aqui.</p>
      </div>

      <template v-else>
        <!-- celular: uma coluna, uma acao por vez. Desktop (lg+): decisao a esquerda, historico do processo a direita -->
        <div class="lg:grid lg:grid-cols-[minmax(0,1fr)_minmax(0,1.2fr)] lg:items-start lg:gap-10">
        <!-- card e botoes no mesmo eixo: uma coluna centralizada, da mesma largura -->
        <div class="mx-auto flex w-full max-w-md min-w-0 flex-col items-center">
        <!-- overflow-x-clip (e nao overflow-x-hidden): corta so o eixo horizontal, para o arrasto lateral nao criar rolagem.
             Com overflow-x-hidden, o vertical virava "auto" e cortava a sombra do vidro na borda de baixo. touch-pan-y: o dedo na horizontal e do card -->
        <div class="relative w-full overflow-x-clip py-4 lg:py-0" role="region" aria-label="Processo em decisão">
          <!-- Pilha: o proximo card aparece por baixo, dando a sensacao de fila -->
          <div v-if="itens[1]" class="absolute inset-x-6 top-7 h-[calc(100%-3.5rem)] rounded-3xl bg-slate-50 ring-1 ring-slate-200 dark:bg-slate-900 dark:ring-slate-600" aria-hidden="true" />
          <div
            ref="elemento"
            class="relative touch-pan-y select-none"
            :class="{ 'sig-tremor': tremer }"
            @touchend="decidirPeloGesto"
            @touchcancel="encerrarToque"
          >
            <CartaoDespacho
              :key="atual.processoId"
              :item="atual"
              :arrasto="arrasto"
              :progresso="progresso"
              :bloqueado-direita="bloqueadoDireita"
              :bloqueado-esquerda="bloqueadoEsquerda"
              :arrastando="tocando"
            />
          </div>
        </div>

        <!-- lg: botoes mais perto do card e um pouco mais baixos: no 1440×900 ficam acima da barra do carrinho, sem rolar -->
        <div class="mt-8 grid w-full grid-cols-2 gap-3 lg:mt-5">
          <button
            type="button"
            class="botao-vidro min-h-14 justify-center text-base lg:min-h-12"
            :disabled="enviando"
            @click="abrirDevolucao"
          >
            <span aria-hidden="true">←</span> Devolver
          </button>
          <button
            type="button"
            class="botao-sig min-h-14 text-base lg:min-h-12"
            :disabled="enviando"
            @click="enfileirar"
          >
            Enfileirar <span aria-hidden="true">→</span>
          </button>
        </div>
        <p class="mt-4 w-full text-center text-xs text-slate-500 dark:text-slate-400 lg:hidden">
          No celular: arraste o card para a direita para enfileirar, ou para a esquerda para devolver.
        </p>
        </div>

        <!-- historico do processo em evidencia (so desktop): troca junto com o card -->
        <aside class="hidden lg:block" aria-label="Histórico do processo em evidência">
          <!-- altura limitada a janela: o cabecalho fica fixo e so a linha do tempo rola, sem competir com o card da esquerda -->
          <div class="vidro sticky top-24 flex max-h-[calc(100dvh-7.5rem)] flex-col overflow-hidden rounded-3xl p-6 xl:p-8">
            <div class="shrink-0">
              <p class="rotulo-secao">Em evidência · {{ atual.numero }}</p>
              <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">{{ atual.assunto }}</p>
            </div>

            <!-- o scroll corta tambem no eixo X: o anel que pulsa e o brilho do marcador saem para a esquerda.
                 -m-4 p-4 da a folga sem mexer no alinhamento (a margem negativa e compensada pelo padding) -->
            <div class="-m-4 min-h-0 flex-1 overflow-y-auto overscroll-contain p-4">
              <div v-if="linha && linha.etapas.length > 0" class="mt-6">
                <LinhaDoTempo :etapas="linha.etapas" :atual="linha.atual" />
              </div>
              <!-- sem movimentacao anterior: estado de vazio sutil, no mesmo vidro dos skeletons -->
              <div
                v-else-if="linha"
                role="status"
                class="mt-6 flex flex-col items-center rounded-2xl bg-slate-50 px-6 py-8 text-center ring-1 ring-inset ring-slate-200  dark:bg-slate-900 dark:ring-slate-600"
              >
                <span class="flex h-12 w-12 items-center justify-center rounded-full bg-white/60 text-slate-500 ring-1 ring-inset ring-slate-200 dark:bg-white/10 dark:text-slate-400 dark:ring-slate-600" aria-hidden="true">
                  <svg class="h-6 w-6" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                    <polyline points="22 12 16 12 14 15 10 15 8 12 2 12" />
                    <path d="M5.45 5.11L2 12v6a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2v-6l-3.45-6.89A2 2 0 0 0 16.76 4H7.24a2 2 0 0 0-1.79 1.11z" />
                  </svg>
                </span>
                <p class="mt-4 text-sm text-slate-600 dark:text-slate-400">Nenhum histórico de movimentação para este processo</p>
              </div>
              <p v-else-if="linhaErro" role="alert" class="mt-6 rounded-xl bg-red-500/10 px-4 py-3 text-sm text-red-700 ring-1 ring-inset ring-red-500/30 dark:text-red-300">
                Não foi possível carregar o histórico deste processo.
              </p>
              <div v-else class="mt-6 space-y-4" aria-busy="true">
                <div class="h-16 animate-pulse rounded-2xl bg-slate-200 dark:bg-slate-800" />
                <div class="h-24 animate-pulse rounded-2xl bg-slate-200 dark:bg-slate-800" />
              </div>
            </div>
          </div>
        </aside>
        </div>
      </template>


      <p
        v-if="mensagem"
        role="status"
        class="fixed inset-x-4 top-[calc(env(safe-area-inset-top)+4.75rem)] z-40 mx-auto max-w-md rounded-2xl px-4 py-3 text-center text-sm font-medium shadow-xl ring-1 ring-inset "
        :class="{
          'bg-emerald-500/90 text-slate-950 ring-white/30': mensagem.tipo === 'ok',
          'bg-amber-400/95 text-slate-950 ring-white/30': mensagem.tipo === 'aviso',
          'bg-red-600/95 text-white ring-white/20': mensagem.tipo === 'erro',
        }"
      >
        {{ mensagem.texto }}
      </p>
    </main>

    <!-- Carrinho de assinatura: o contador e a porta para revisar o lote -->
    <BarraCarrinho @abrir="loteAberto = true" />
    <LoteAssinatura :aberto="loteAberto" @fechar="loteAberto = false" />

    <!-- Devolucao: motivo obrigatorio -->
    <div v-if="modalAberto && atual" class="fixed inset-0 z-50 flex items-end justify-center bg-slate-950/60 p-4 backdrop-blur-sm sm:items-center" @keydown.esc="modalAberto = false">
      <form class="vidro-modal w-full max-w-md rounded-3xl p-6 shadow-2xl" @submit.prevent="confirmarDevolucao">
        <h2 class="titulo-secao">Devolver processo {{ atual.numero }}</h2>
        <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">Diga o que falta. O motivo fica registrado no histórico do processo.</p>
        <label for="motivo-devolucao" class="mt-5 block text-sm font-medium text-slate-700 dark:text-slate-300">Motivo</label>
        <textarea
          id="motivo-devolucao"
          v-model="motivo"
          :maxlength="MOTIVO_MAX"
          rows="4"
          class="campo mt-2 min-h-28 py-3"
          placeholder="Ex.: falta a planilha de reajuste do Anexo II."
          required
        />
        <p class="mt-2 text-right text-xs text-slate-500 dark:text-slate-400">{{ motivo.length }}/{{ MOTIVO_MAX }}</p>
        <div class="mt-5 grid grid-cols-2 gap-3">
          <button type="button" class="botao-vidro justify-center" @click="modalAberto = false">Cancelar</button>
          <button type="submit" class="botao-primario justify-center" :disabled="!motivoValido || enviando">
            {{ enviando ? 'Enviando…' : 'Devolver' }}
          </button>
        </div>
      </form>
    </div>
  </div>
</template>
