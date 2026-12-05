<script setup lang="ts">
/**
 * Revisao e assinatura do lote. Abre sobre o Despacho com o que foi enfileirado nesta sessao.
 *  1. revisao: lista limpa e total em destaque; o gestor pode tirar item antes de assinar;
 *  2. processando: cria o lote (POST) e depois autoriza (POST /autorizar, mock do Gov.br);
 *  3. resultado: os validos aparecem como assinados; os que o backend ejetou viram alerta com o motivo;
 *  4. recusado: a criacao foi barrada (422 LOTE_RECUSADO); o gestor remove os processos e revisa.
 * Sair do lote nao e erro: e a protecao funcionando (Escudo de Risco ou Auditoria de Hash).
 */
import { computed, ref, watch } from 'vue'
import PainelLateral from '@/components/ui/PainelLateral.vue'
import { ApiError } from '@/services/api'
import { autorizarLoteAssinatura, criarLoteAssinatura } from '@/services/loteAssinaturaService'
import { useCarrinhoAssinatura } from '@/stores/carrinhoAssinatura'
import type { ItemLote, ItemRecusadoLote, LoteAssinatura } from '@/types/api'
import { formatarMoeda } from '@/utils/format'

const props = defineProps<{ aberto: boolean }>()
const emit = defineEmits<{ fechar: [] }>()

const carrinho = useCarrinhoAssinatura()

type Fase = 'revisao' | 'processando' | 'falha' | 'recusado' | 'resultado'
const fase = ref<Fase>('revisao')
/** Lote criado no servidor. Existe so depois da criacao: se a autorizacao falhar, a tentativa repete este mesmo lote. */
const lote = ref<LoteAssinatura | null>(null)
const resultado = ref<ItemLote[]>([])
const recusados = ref<ItemRecusadoLote[]>([])
const erro = ref<string | null>(null)

const processando = computed(() => fase.value === 'processando')
const itens = computed(() => carrinho.itens)
const assinados = computed(() => resultado.value.filter((i) => i.estado === 'ASSINADO'))
const ejetados = computed(() => resultado.value.filter((i) => i.estado === 'FALHA'))

/** Motivos estaveis do backend (MotivoLote) em texto para o gestor. Os dois protetores sao o argumento de transparencia. */
const MOTIVOS: Record<string, { titulo: string; descricao: string; protetor?: string }> = {
  DOCUMENTO_ALTERADO: {
    titulo: 'Documento alterado depois de enfileirado',
    descricao: 'O conteúdo mudou desde a revisão. A versão a assinar não é a que você conferiu, então o processo ficou de fora.',
    protetor: 'A Auditoria de Hash protegeu o prefeito.',
  },
  RISCO_VERMELHO: {
    titulo: 'Aditivo acima do teto legal',
    descricao: 'O acréscimo ultrapassa o limite da Lei 14.133/2021, art. 125. A assinatura foi bloqueada.',
    protetor: 'O Escudo de Risco protegeu o prefeito.',
  },
  FORA_DA_FILA: {
    titulo: 'Saiu da sua fila',
    descricao: 'O processo não está mais aguardando a sua assinatura.',
  },
  JA_EM_LOTE: {
    titulo: 'Já está em outro lote',
    descricao: 'Este processo já tem uma assinatura pendente ou concluída.',
  },
  SEM_HASH: {
    titulo: 'Sem integridade verificável',
    descricao: 'O documento não tem hash registrado, então não há como garantir o que será assinado.',
  },
  NAO_ENCONTRADO: {
    titulo: 'Processo não encontrado',
    descricao: 'Ele pode ter sido removido ou não pertence a este município.',
  },
}
const MOTIVO_PADRAO = { titulo: 'Não entrou no lote', descricao: 'O processo não atendeu às regras de assinatura.' }
function motivoDe(codigo: string | null | undefined) {
  return MOTIVOS[codigo ?? ''] ?? MOTIVO_PADRAO
}

const subtitulo = computed(() => {
  switch (fase.value) {
    case 'revisao':
      return carrinho.quantidade === 0 ? 'Nada enfileirado nesta sessão' : 'Revise antes de assinar'
    case 'processando':
      return 'Criando o lote e registrando a autorização'
    case 'falha':
      return 'A autorização não foi concluída'
    case 'recusado':
      return 'O lote não pôde ser criado'
    case 'resultado':
      return ejetados.value.length ? 'Lote processado com ressalvas' : 'Lote assinado'
  }
})

async function assinar() {
  if (processando.value || carrinho.quantidade === 0) return
  erro.value = null
  fase.value = 'processando'
  try {
    if (!lote.value) {
      lote.value = await criarLoteAssinatura(carrinho.itens.map((i) => i.processoId))
    }
    await autorizar()
  } catch (e) {
    tratarErro(e)
  }
}

async function autorizar() {
  const autorizado = await autorizarLoteAssinatura(lote.value!.id)
  lote.value = autorizado
  resultado.value = autorizado.itens
  // o que foi processado (assinado ou barrado pelo backend) sai do carrinho; o resultado fica na tela
  autorizado.itens.forEach((i) => carrinho.remover(i.processoId))
  fase.value = 'resultado'
}

function tratarErro(e: unknown) {
  if (e instanceof ApiError && e.codigo === 'LOTE_RECUSADO') {
    recusados.value = (e.problem.detalhes?.itens as ItemRecusadoLote[] | undefined) ?? []
    fase.value = 'recusado'
    return
  }
  const mensagem = e instanceof ApiError ? (e.problem.detail ?? e.message) : 'Não foi possível concluir. Tente de novo.'
  if (lote.value) {
    // o lote ja existe no servidor: a proxima tentativa e so a autorizacao
    erro.value = mensagem
    fase.value = 'falha'
  } else {
    erro.value = mensagem
    fase.value = 'revisao'
  }
}

/** Recusado na criacao: tira os processos com pendencia do carrinho e volta a revisao com os demais. */
function removerRecusados() {
  recusados.value.forEach((r) => carrinho.remover(r.processoId))
  recusados.value = []
  fase.value = 'revisao'
}

function reiniciar() {
  fase.value = 'revisao'
  lote.value = null
  resultado.value = []
  recusados.value = []
  erro.value = null
}

// Ao reabrir depois de um resultado, a tela comeca limpa (o carrinho ja e outro).
watch(
  () => props.aberto,
  (aberto) => {
    if (aberto && (fase.value === 'resultado' || fase.value === 'recusado')) reiniciar()
  },
)

function fechar() {
  if (!processando.value) emit('fechar')
}
</script>

<template>
  <PainelLateral
    :aberto="aberto"
    titulo="Lote de assinatura"
    :subtitulo="subtitulo"
    :persistente="processando"
    @fechar="fechar"
  >
    <!-- Total em destaque: e a primeira coisa que o gestor le -->
    <section v-if="fase === 'revisao' || fase === 'falha' || fase === 'processando'" aria-label="Resumo do lote">
      <p class="rotulo-secao">Valor total em jogo</p>
      <p class="mt-2 text-4xl font-bold tracking-tight tabular-nums text-slate-900 dark:text-slate-50">
        {{ formatarMoeda(carrinho.total) }}
      </p>
      <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">
        {{ carrinho.quantidade === 1 ? '1 processo' : `${carrinho.quantidade} processos` }} no lote
      </p>
    </section>

    <!-- Lista limpa: sem tira de rolagem horizontal, o valor e o contrato em uma linha de apoio -->
    <section v-if="(fase === 'revisao' || fase === 'falha') && itens.length" class="mt-6" aria-label="Processos do lote">
      <ul class="divide-y divide-slate-900/[0.06] dark:divide-white/10 rounded-2xl border border-slate-900/[0.06] dark:border-white/10 bg-slate-50 dark:bg-white/[0.03]">
        <li v-for="item in itens" :key="item.processoId" class="flex items-start gap-3 px-4 py-3.5">
          <div class="min-w-0 flex-1">
            <p class="flex items-center gap-2 text-sm font-semibold text-slate-900 dark:text-slate-100">
              <span class="font-mono tabular-nums">{{ item.numero }}</span>
            </p>
            <p class="mt-0.5 line-clamp-2 text-sm text-slate-700 dark:text-slate-300">{{ item.assunto }}</p>
            <p v-if="item.contratoNumero || item.fornecedor" class="mt-1 truncate text-xs text-slate-500 dark:text-slate-400">
              <span v-if="item.contratoNumero">Contrato {{ item.contratoNumero }}</span>
              <span v-if="item.contratoNumero && item.fornecedor"> · </span>
              <span v-if="item.fornecedor">{{ item.fornecedor }}</span>
            </p>
          </div>
          <div class="flex shrink-0 flex-col items-end gap-1">
            <span class="text-sm font-semibold tabular-nums text-slate-900 dark:text-slate-100">
              {{ item.valor == null ? 'Sem valor' : formatarMoeda(item.valor) }}
            </span>
            <button
              v-if="fase === 'revisao'"
              type="button"
              class="-mr-1 flex min-h-9 items-center rounded-lg px-2 text-xs font-medium text-slate-500 transition hover:bg-slate-900/5 hover:text-rose-600 dark:text-slate-400 dark:hover:bg-white/10 dark:hover:text-rose-300"
              :aria-label="`Remover ${item.numero} do lote`"
              @click="carrinho.remover(item.processoId)"
            >
              Remover
            </button>
          </div>
        </li>
      </ul>
    </section>

    <!-- Vazio: o carrinho foi esvaziado por dentro do painel -->
    <div v-if="fase === 'revisao' && carrinho.quantidade === 0" class="py-10 text-center">
      <p class="text-base font-semibold text-slate-900 dark:text-slate-100">Nenhum processo no lote</p>
      <p class="mt-2 text-sm text-slate-600 dark:text-slate-400">No Despacho, arraste um processo para a direita para enfileirá-lo.</p>
    </div>

    <!-- Erro de autorizacao: o lote existe, a tentativa repete so a autorizacao -->
    <p v-if="erro && fase === 'falha'" role="alert" class="mt-5 rounded-xl bg-amber-400/15 px-4 py-3 text-sm text-amber-900 ring-1 ring-inset ring-amber-400/40 dark:text-amber-200">
      {{ erro }}
    </p>

    <!-- Processando: o gestor ve que nada foi assinado ainda -->
    <div v-if="fase === 'processando'" class="mt-10 flex flex-col items-center text-center" role="status" aria-live="polite">
      <span class="h-10 w-10 animate-spin rounded-full border-[3px] border-slate-300 border-t-[#1351b4] dark:border-slate-700 dark:border-t-[#5b8fe0]" aria-hidden="true" />
      <p class="mt-4 text-sm font-medium text-slate-700 dark:text-slate-300">Não feche esta tela até concluir.</p>
    </div>

    <!-- Recusado antes de existir lote: 422 LOTE_RECUSADO com o motivo de cada processo -->
    <div v-if="fase === 'recusado'" class="space-y-3">
      <p class="text-sm text-slate-700 dark:text-slate-300">
        Este lote não pode ser criado enquanto os processos abaixo tiverem pendências. Remova-os para assinar os demais.
      </p>
      <article
        v-for="(r, i) in recusados"
        :key="r.processoId"
        class="sig-surgir rounded-2xl border border-rose-500/30 bg-rose-500/[0.06] p-4"
        :style="{ animationDelay: `${i * 120}ms` }"
      >
        <p class="font-mono text-sm font-semibold text-slate-900 dark:text-slate-100">{{ r.numero }}</p>
        <p class="mt-1 text-sm font-semibold text-rose-700 dark:text-rose-300">{{ motivoDe(r.motivo).titulo }}</p>
        <p class="mt-1 text-sm text-slate-700 dark:text-slate-300">{{ motivoDe(r.motivo).descricao }}</p>
        <p v-if="motivoDe(r.motivo).protetor" class="mt-2 text-sm font-semibold text-slate-900 dark:text-slate-100">
          {{ motivoDe(r.motivo).protetor }}
        </p>
      </article>
    </div>

    <!-- Resultado: os validos confirmados; os ejetados em alerta, com o motivo -->
    <div v-if="fase === 'resultado'" class="space-y-6">
      <section v-if="assinados.length" aria-label="Processos assinados">
        <p class="text-base font-semibold text-slate-900 dark:text-slate-100">
          {{ assinados.length === 1 ? '1 processo assinado' : `${assinados.length} processos assinados` }}
        </p>
        <ul class="mt-3 space-y-2">
          <li
            v-for="(item, i) in assinados"
            :key="item.processoId"
            class="sig-surgir flex items-center gap-3 rounded-2xl border border-emerald-500/30 bg-emerald-500/[0.07] px-4 py-3"
            :style="{ animationDelay: `${i * 120}ms` }"
          >
            <span class="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-emerald-400 text-slate-950" aria-hidden="true">
              <svg class="h-4 w-4" viewBox="0 0 20 20" fill="currentColor"><path fill-rule="evenodd" d="M16.7 5.3a1 1 0 0 1 0 1.4l-7.5 7.5a1 1 0 0 1-1.4 0L3.3 9.7a1 1 0 1 1 1.4-1.4l3.8 3.8 6.8-6.8a1 1 0 0 1 1.4 0Z" clip-rule="evenodd" /></svg>
            </span>
            <div class="min-w-0">
              <p class="font-mono text-sm font-semibold text-slate-900 dark:text-slate-100">{{ item.numero }}</p>
              <p class="text-xs text-slate-600 dark:text-slate-400">Assinado com a versão {{ item.versaoDocumento }} do documento</p>
            </div>
          </li>
        </ul>
      </section>

      <section v-if="ejetados.length" aria-label="Processos que ficaram de fora">
        <p class="text-base font-semibold text-slate-900 dark:text-slate-100">
          {{ ejetados.length === 1 ? '1 processo ficou de fora' : `${ejetados.length} processos ficaram de fora` }}
        </p>
        <ul class="mt-3 space-y-3">
          <li
            v-for="(item, i) in ejetados"
            :key="item.processoId"
            class="sig-surgir rounded-2xl border border-amber-400/50 bg-amber-400/[0.08] p-4 shadow-lg shadow-amber-500/10"
            :style="{ animationDelay: `${(assinados.length + i) * 120}ms` }"
          >
            <p class="font-mono text-sm font-semibold text-slate-900 dark:text-slate-100">{{ item.numero }}</p>
            <p class="mt-1 text-sm font-semibold text-amber-800 dark:text-amber-300">{{ motivoDe(item.motivo).titulo }}</p>
            <p class="mt-1 text-sm text-slate-700 dark:text-slate-300">{{ motivoDe(item.motivo).descricao }}</p>
            <p v-if="motivoDe(item.motivo).protetor" class="mt-3 flex items-center gap-2 text-sm font-semibold text-slate-900 dark:text-slate-100">
              <svg class="h-4 w-4 shrink-0 text-amber-600 dark:text-amber-400" viewBox="0 0 20 20" fill="currentColor" aria-hidden="true"><path fill-rule="evenodd" d="M10 1.5 3.5 4v5.2c0 4.1 2.7 7.6 6.5 8.8 3.8-1.2 6.5-4.7 6.5-8.8V4L10 1.5Z" clip-rule="evenodd" /></svg>
              {{ motivoDe(item.motivo).protetor }}
            </p>
          </li>
        </ul>
      </section>
    </div>

    <template #rodape>
      <p v-if="fase === 'resultado'" class="mb-3 text-center text-xs text-slate-500 dark:text-slate-400">
        Assinatura simulada localmente. A autorização Gov.br ainda não está conectada.
      </p>

      <button
        v-if="fase === 'revisao' || fase === 'falha'"
        type="button"
        class="flex min-h-14 w-full items-center justify-center gap-3 rounded-xl bg-[#1351b4] px-5 text-base font-semibold text-white shadow-lg shadow-[#1351b4]/40 ring-1 ring-inset ring-white/20 transition hover:bg-[#0c3f96] active:scale-[0.98] focus-visible:outline-[#5b8fe0] disabled:cursor-not-allowed disabled:opacity-50 disabled:shadow-none"
        :disabled="carrinho.quantidade === 0"
        @click="assinar"
      >
        <svg class="h-5 w-5" viewBox="0 0 20 20" fill="currentColor" aria-hidden="true"><path fill-rule="evenodd" d="M10 1.5 3.5 4v5.2c0 4.1 2.7 7.6 6.5 8.8 3.8-1.2 6.5-4.7 6.5-8.8V4L10 1.5Zm-1.1 11.6-2.9-2.9 1.1-1.1 1.8 1.8 3.9-3.9 1.1 1.1-5 5Z" clip-rule="evenodd" /></svg>
        {{ fase === 'falha' ? 'Tentar autorizar novamente' : 'Assinar Lote com Gov.br' }}
      </button>
      <p v-if="fase === 'revisao'" class="mt-3 text-center text-xs text-slate-500 dark:text-slate-400">
        Assinatura simulada localmente. A autorização Gov.br ainda não está conectada.
      </p>

      <button
        v-if="fase === 'recusado'"
        type="button"
        class="botao-primario min-h-14 w-full text-base"
        @click="removerRecusados"
      >
        Remover estes e revisar o lote
      </button>

      <button
        v-if="fase === 'resultado'"
        type="button"
        class="botao-vidro min-h-12 w-full justify-center text-base"
        @click="emit('fechar')"
      >
        Concluir
      </button>
    </template>
  </PainelLateral>
</template>
