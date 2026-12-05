<script setup lang="ts">
import BotaoVoltar from '@/components/ui/BotaoVoltar.vue'
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import BotaoExportarPdf from '@/components/ui/BotaoExportarPdf.vue'
import LinhaDoTempo from '@/components/processo/LinhaDoTempo.vue'
import { buscarLinhaDoTempo } from '@/services/processoService'
import type { LinhaDoTempoResposta } from '@/types/api'
import { rotuloFluxo } from '@/utils/processo'

const route = useRoute()

const dados = ref<LinhaDoTempoResposta | null>(null)
const carregando = ref(true)
const erro = ref(false)

const id = computed(() => String(route.params.id))

async function carregar() {
  carregando.value = true
  erro.value = false
  try {
    dados.value = await buscarLinhaDoTempo(id.value)
  } catch {
    erro.value = true
  } finally {
    carregando.value = false
  }
}
onMounted(carregar)
</script>

<template>
  <div class="relative min-h-dvh overflow-x-clip">
    <main class="relative mx-auto max-w-3xl px-4 pb-[calc(env(safe-area-inset-bottom)+3rem)] pt-8 sm:px-6 sm:pt-12">
      <BotaoVoltar :para="{ name: 'processos' }" rotulo="Voltar para processos" />

      <div v-if="carregando" class="mt-6 space-y-4" aria-busy="true">
        <div class="h-24 animate-pulse rounded-2xl bg-slate-200 dark:bg-slate-800" />
        <div class="h-40 animate-pulse rounded-2xl bg-slate-200 dark:bg-slate-800" />
      </div>

      <div v-else-if="erro || !dados" class="cartao mt-6 text-center">
        <h1 class="titulo-secao">Processo não encontrado</h1>
        <p class="mt-2 text-sm text-slate-600 dark:text-slate-400">Ele não existe ou não pertence a este município.</p>
        <button type="button" class="botao-primario mt-6" @click="carregar">Tentar novamente</button>
      </div>

      <template v-else>
        <p class="mt-6 rotulo-secao">Processo {{ dados.processo.numero }} · {{ rotuloFluxo(dados.processo.tipo) }}</p>
        <div class="mt-3 flex flex-wrap items-start justify-between gap-3">
          <h1 class="titulo-pagina min-w-0">{{ dados.processo.assunto }}</h1>
          <div class="flex flex-wrap gap-2">
            <BotaoExportarPdf :rota="`/api/v1/processos/${encodeURIComponent(id)}/dossie-tce`" :nome-padrao="`dossie-tce-processo-${dados.processo.numero.replace(/[^A-Za-z0-9._-]/g, '-')}.pdf`" rotulo="Gerar Dossiê TCE" icone="escudo" />
            <BotaoExportarPdf :rota="`/api/v1/processos/${encodeURIComponent(id)}/exportar`" :nome-padrao="`processo-${dados.processo.numero.replace(/[^A-Za-z0-9._-]/g, '-')}.pdf`" />
          </div>
        </div>
        <p v-if="dados.processo.prioridade === 'VIP'" class="mt-3 inline-flex rounded-full bg-primary/10 px-3 py-1 text-xs font-semibold uppercase tracking-wide text-primary">Prioridade VIP</p>

        <div class="mt-10">
          <LinhaDoTempo :etapas="dados.etapas" :atual="dados.atual" />
        </div>
      </template>
    </main>
  </div>
</template>
