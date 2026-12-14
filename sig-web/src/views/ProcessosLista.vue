<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import EstadoVazio from '@/components/ui/EstadoVazio.vue'
import Paginacao from '@/components/ui/Paginacao.vue'
import { buscarAlertasPrazo, listarProcessos, type GrupoAlertaPrazo } from '@/services/processoService'
import type { ProcessoResumo } from '@/types/api'
import { formatarDataHora } from '@/utils/format'
import { rotuloFluxo } from '@/utils/processo'
import PontoStatus from '@/components/ui/PontoStatus.vue'

/**
 * Processos em tramitacao do municipio, do prazo mais curto para o mais longo. Cada cartao abre o detalhe
 * (linha do tempo). Listagem minima: sem filtros ainda; o backend ja aceita tipo e status quando precisar.
 */
const TAMANHO_PAGINA = 20

const router = useRouter()
const abrir = (id: string) => router.push({ name: 'processo', params: { id } })
const itens = ref<ProcessoResumo[]>([])
const pagina = ref(0)
const totalPaginas = ref(0)
const total = ref(0)
const carregando = ref(true)
const erro = ref(false)
/** Alertas de prazo por mesa (vencidos e a vencer em 3 dias). Falha aqui nao derruba a lista. */
const alertas = ref<GrupoAlertaPrazo[]>([])

async function carregar() {
  carregando.value = true
  erro.value = false
  try {
    const pag = await listarProcessos({ pagina: pagina.value, tamanho: TAMANHO_PAGINA })
    itens.value = pag.conteudo
    totalPaginas.value = pag.totalPaginas
    total.value = pag.total
  } catch {
    erro.value = true
  } finally {
    carregando.value = false
  }
}

function mudarPagina(nova: number) {
  pagina.value = nova
  void carregar()
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

onMounted(() => {
  void carregar()
  buscarAlertasPrazo(3).then((g) => (alertas.value = g)).catch(() => (alertas.value = []))
})

type Tom = 'critico' | 'atencao' | 'normal'

/** Prazo vencido e critico; ate 24 h, atencao; o resto segue normal. Sem prazo, nada a destacar. */
function tomDoPrazo(p: ProcessoResumo): Tom {
  if (!p.prazoFinal) return 'normal'
  const restante = new Date(p.prazoFinal).getTime() - Date.now()
  if (restante < 0) return 'critico'
  return restante < 24 * 3600_000 ? 'atencao' : 'normal'
}

const CLASSE_TOM: Record<Tom, string> = {
  critico: 'badge-critico',
  atencao: 'badge-alerta',
  normal: 'badge-neutro',
}

function rotuloPrazo(p: ProcessoResumo): string {
  if (!p.prazoFinal) return 'Sem prazo'
  const restante = new Date(p.prazoFinal).getTime() - Date.now()
  if (restante < 0) return 'Prazo vencido'
  return `Prazo ${formatarDataHora(p.prazoFinal)}`
}

const semProcessos = computed(() => !carregando.value && !erro.value && itens.value.length === 0)
</script>

<template>
  <div class="relative min-h-dvh overflow-x-clip">
    <main class="relative w-full px-4 pb-[calc(env(safe-area-inset-bottom)+2rem)] pt-4 sm:px-6">

      <p class="mt-4 rotulo-secao">Processos</p>
      <h1 class="mt-1 titulo-pagina">Processos em tramitação</h1>
      <section v-if="alertas.length" class="mt-5 rounded-xl border border-amber-300 bg-amber-50 p-4 dark:border-amber-900 dark:bg-amber-950/30" aria-label="Alertas de prazo">
        <p class="rotulo-secao">Alertas de prazo · vencidos ou a vencer em 3 dias</p>
        <ul class="mt-2 space-y-1 text-sm text-slate-800 dark:text-slate-200">
          <li v-for="g in alertas" :key="g.mesa">
            <span class="font-semibold">{{ g.mesa }}</span>: {{ g.total }} processo(s)<span v-if="g.vencidos" class="font-semibold text-red-700 dark:text-red-300">, {{ g.vencidos }} vencido(s)</span>
          </li>
        </ul>
      </section>

      <p class="mt-2 max-w-2xl text-sm text-slate-600 dark:text-slate-400">
        Do prazo mais curto para o mais longo. Abra um processo para ver por onde ele passou e em que mesa está agora.
      </p>

      <div v-if="carregando" class="mt-6 space-y-3" aria-busy="true">
        <div v-for="n in 4" :key="n" class="h-24 animate-pulse rounded-2xl bg-slate-50 ring-1 ring-inset ring-slate-200  dark:bg-slate-900 dark:ring-slate-600" />
      </div>

      <div v-else-if="erro" class="vidro mt-6 rounded-2xl p-6 text-center">
        <p class="text-lg font-semibold text-slate-900 dark:text-slate-100">Não foi possível carregar os processos</p>
        <button type="button" class="botao-primario mt-4" @click="carregar">Tentar novamente</button>
      </div>

      <div v-else-if="semProcessos" class="vidro mt-6 rounded-2xl">
        <EstadoVazio
          variante="vazio"
          titulo="Nenhum processo em tramitação"
          descricao="Quando um processo for aberto no município, ele aparece aqui."
        />
      </div>

      <template v-else>
        <p class="mt-6 text-right text-sm text-slate-500 dark:text-slate-400">{{ total }} {{ total === 1 ? 'processo' : 'processos' }}</p>

        <div class="mt-2 overflow-x-auto border border-slate-300 dark:border-slate-700">
          <table class="tabela-fiscal tabela-texto" aria-label="Lista de processos">
            <thead>
              <tr><th>Número</th><th>Assunto</th><th>Tipo</th><th>Situação</th><th>Mesa</th><th>Prazo</th></tr>
            </thead>
            <tbody>
              <tr v-for="p in itens" :key="p.id" class="cursor-pointer" @click="abrir(p.id)">
                <td class="font-semibold">
                  <RouterLink :to="{ name: 'processo', params: { id: p.id } }" class="font-mono text-xs text-slate-700 underline-offset-2 hover:underline dark:text-slate-300" @click.stop>{{ p.numero }}</RouterLink>
                  <span v-if="p.prioridade === 'VIP'" class="ml-1.5 text-xs font-semibold uppercase tracking-wider text-primary">VIP</span>
                </td>
                <td class="max-w-md !whitespace-normal truncate">{{ p.assunto }}</td>
                <td>{{ rotuloFluxo(p.tipo) }}</td>
                <td><PontoStatus :tom="tomDoPrazo(p) === 'critico' ? 'travado' : 'andamento'" :texto="rotuloFluxo(p.statusAtual)" /></td>
                <td>{{ rotuloFluxo(p.mesaAtual) }}</td>
                <td><span class="badge" :class="CLASSE_TOM[tomDoPrazo(p)]">{{ rotuloPrazo(p) }}</span></td>
              </tr>
            </tbody>
          </table>
        </div>

        <div v-if="totalPaginas > 1" class="mt-6">
          <Paginacao :pagina="pagina" :total-paginas="totalPaginas" :total="total" :tamanho="TAMANHO_PAGINA" :desabilitado="carregando" @mudar="mudarPagina" />
        </div>
      </template>
    </main>
  </div>
</template>
