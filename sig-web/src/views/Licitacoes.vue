<script setup lang="ts">
import { computed, ref } from 'vue'
import CabecalhoModulo from '@/components/fiscal/CabecalhoModulo.vue'
import EstadoModulo from '@/components/fiscal/EstadoModulo.vue'
import BarraProgresso from '@/components/ui/BarraProgresso.vue'
import PontoStatus from '@/components/ui/PontoStatus.vue'
import IndicadorFiscal from '@/components/fiscal/IndicadorFiscal.vue'
import { useModuloFiscal } from '@/composables/useModuloFiscal'
import { useAuthStore } from '@/stores/authStore'
import { avancarLicitacao, buscarLicitacoes, criarLicitacao } from '@/services/licitacaoService'
import type { EtapaLicitacao, LicitacaoItem } from '@/types/api'
import { formatarMoeda, formatarMoedaCompacta } from '@/utils/format'
import { agruparPorEtapa, ETAPAS_ORDEM, formatarDias, MODALIDADES, rotuloModalidade } from '@/utils/licitacao'

const auth = useAuthStore()
const { dados, carregando, erro, vazio, carregar } = useModuloFiscal(buscarLicitacoes)
const podeGerir = computed(() => auth.temAlgumPapel('PREFEITO', 'SECRETARIO', 'GESTOR_CONTRATO'))

const colunas = computed(() => agruparPorEtapa(dados.value?.itens ?? []))
/** Quanto do ciclo da Lei 14.133 a compra ja percorreu (DFD = 1/7 ... homologacao = 7/7). */
const fracaoDoCiclo = (e: EtapaLicitacao) => (ETAPAS_ORDEM.indexOf(e) + 1) / ETAPAS_ORDEM.length
const resumoEtapa = (e: EtapaLicitacao) => dados.value?.etapas.find((x) => x.etapa === e)
const concluidas = computed(() => (dados.value?.itens ?? []).filter((i) => i.situacao === 'CONCLUIDA'))

const visao = ref<'tabela' | 'quadro'>('tabela')
const emAndamento = computed(() => (dados.value?.itens ?? []).filter((i) => i.situacao === 'EM_ANDAMENTO'))
const trabalhando = ref<string | null>(null)
const aviso = ref('')
async function avancar(i: LicitacaoItem) {
  trabalhando.value = i.id
  aviso.value = ''
  try {
    await avancarLicitacao(i.id)
    await carregar()
  } catch {
    aviso.value = `Não foi possível avançar ${i.numero}. Tente novamente.`
  } finally {
    trabalhando.value = null
  }
}

const abrindo = ref(false)
const form = ref({ numero: '', objeto: '', modalidade: 'PREGAO', valorEstimado: 0 })
async function criar() {
  aviso.value = ''
  try {
    await criarLicitacao({ ...form.value, valorEstimado: Number(form.value.valorEstimado) })
    form.value = { numero: '', objeto: '', modalidade: 'PREGAO', valorEstimado: 0 }
    abrindo.value = false
    await carregar()
  } catch {
    aviso.value = 'Não foi possível abrir a compra. Confira se o número já não existe.'
  }
}
</script>

<template>
  <div class="relative min-h-dvh overflow-x-clip">
    <main class="relative w-full px-4 pb-12 pt-4 sm:px-6">
      <CabecalhoModulo
        rotulo="Ciclo de compras"
        titulo="Licitações"
        descricao="Cada compra na sua fase da Lei 14.133 (DFD até a homologação), o tempo médio de cada etapa no município e onde o processo está parado."
      >
        <template #acoes>
          <button v-if="podeGerir && dados" type="button" class="botao-primario" @click="abrindo = !abrindo">Nova compra</button>
        </template>
      </CabecalhoModulo>

      <EstadoModulo v-if="!dados" :carregando="carregando" :erro="erro" :vazio="vazio" @tentar="carregar" />
      <template v-else>
        <p v-if="aviso" class="mt-4 text-sm text-red-700 dark:text-red-300" role="alert">{{ aviso }}</p>

        <form v-if="abrindo" class="cartao mt-6 grid gap-3 sm:grid-cols-2 lg:grid-cols-4" @submit.prevent="criar">
          <label class="grid gap-1 text-sm font-medium">Número
            <input v-model="form.numero" class="campo border border-slate-300 dark:border-slate-700" maxlength="30" required />
          </label>
          <label class="grid gap-1 text-sm font-medium lg:col-span-2">Objeto
            <input v-model="form.objeto" class="campo border border-slate-300 dark:border-slate-700" maxlength="300" required />
          </label>
          <label class="grid gap-1 text-sm font-medium">Modalidade
            <select v-model="form.modalidade" class="campo border border-slate-300 dark:border-slate-700">
              <option v-for="m in MODALIDADES" :key="m.valor" :value="m.valor">{{ m.rotulo }}</option>
            </select>
          </label>
          <label class="grid gap-1 text-sm font-medium">Valor estimado (R$)
            <input v-model.number="form.valorEstimado" type="number" min="0" step="0.01" class="campo border border-slate-300 dark:border-slate-700" required />
          </label>
          <div class="flex items-end gap-2 lg:col-span-3">
            <button type="submit" class="botao-primario">Abrir na etapa DFD</button>
            <button type="button" class="botao-vidro" @click="abrindo = false">Cancelar</button>
          </div>
        </form>

        <section class="mt-6 grid gap-4 sm:grid-cols-2 xl:grid-cols-4" aria-label="Indicadores do ciclo de compras">
          <IndicadorFiscal rotulo="Em andamento" :valor="String(dados.resumo.emAndamento)" :apoio="formatarMoedaCompacta(dados.resumo.valorEmAndamento) + ' estimados'" />
          <IndicadorFiscal
            rotulo="Travadas"
            :valor="String(dados.resumo.travadas)"
            :selo="dados.resumo.travadas ? 'Precisa de atenção' : 'Nenhuma travada'"
            :tom="dados.resumo.travadas ? 'critico' : 'sucesso'"
          />
          <IndicadorFiscal rotulo="Concluídas" :valor="String(dados.resumo.concluidas)" apoio="homologadas" />
          <IndicadorFiscal rotulo="Ciclo médio" :valor="formatarDias(dados.resumo.cicloMedioDias)" apoio="da abertura à homologação" />
        </section>

        <section v-if="dados.gargalos.length" class="cartao mt-6" aria-labelledby="t-gargalos" role="status">
          <h2 id="t-gargalos" class="titulo-secao">Gargalos</h2>
          <ul class="mt-2 grid gap-1 text-sm text-slate-800 dark:text-slate-200">
            <li v-for="g in dados.gargalos" :key="g" class="flex items-start gap-2">
              <span class="badge badge-critico">Travado</span><span>{{ g }}</span>
            </li>
          </ul>
        </section>

        <div class="mt-6 flex items-center justify-between">
          <h2 class="titulo-secao">Compras em andamento ({{ emAndamento.length }})</h2>
          <div class="flex border border-slate-400 dark:border-slate-600" role="group" aria-label="Visão">
            <button type="button" class="px-3 py-1 text-xs font-semibold uppercase tracking-wider" :class="visao === 'tabela' ? 'bg-slate-900 text-white dark:bg-slate-100 dark:text-slate-900' : 'text-slate-700 dark:text-slate-300'" :aria-pressed="visao === 'tabela'" @click="visao = 'tabela'">Tabela</button>
            <button type="button" class="px-3 py-1 text-xs font-semibold uppercase tracking-wider" :class="visao === 'quadro' ? 'bg-slate-900 text-white dark:bg-slate-100 dark:text-slate-900' : 'text-slate-700 dark:text-slate-300'" :aria-pressed="visao === 'quadro'" @click="visao = 'quadro'">Quadro</button>
          </div>
        </div>

        <div v-if="visao === 'tabela'" class="mt-2 overflow-x-auto border border-slate-300 dark:border-slate-700">
          <table class="tabela-fiscal tabela-texto" aria-label="Compras em andamento">
            <thead>
              <tr><th>Número</th><th>Objeto</th><th>Modalidade</th><th>Etapa</th><th>Ciclo</th><th>Dias</th><th>Situação</th><th>Secretaria</th><th>Estimado</th><th v-if="podeGerir">Ação</th></tr>
            </thead>
            <tbody>
              <tr v-for="i in emAndamento" :key="i.id">
                <td class="font-mono text-xs text-slate-700 dark:text-slate-300">{{ i.numero }}</td>
                <td class="max-w-xs truncate !text-left">{{ i.objeto }}</td>
                <td class="!text-left">{{ rotuloModalidade(i.modalidade) }}</td>
                <td class="!text-left">{{ i.etapaRotulo }}</td>
                <td class="!text-left"><BarraProgresso :valor="fracaoDoCiclo(i.etapa)" :tom="i.travada ? 'critico' : 'neutro'" :rotulo="`Ciclo da compra ${i.numero}`" /></td>
                <td>{{ i.diasNaEtapa ?? '—' }}</td>
                <td class="!text-left"><PontoStatus :tom="i.travada ? 'travado' : 'andamento'" :texto="i.travada ? 'Travada' : 'No prazo'" /></td>
                <td class="!text-left">{{ i.secretariaNome ?? '—' }}</td>
                <td>{{ formatarMoeda(i.valorEstimado) }}</td>
                <td v-if="podeGerir"><button type="button" class="font-semibold text-primary hover:underline disabled:opacity-40" :disabled="trabalhando === i.id" @click="avancar(i)">{{ i.etapa === 'HOMOLOGACAO' ? 'Homologar' : 'Avançar' }}</button></td>
              </tr>
              <tr v-if="!emAndamento.length"><td colspan="10" class="!text-left text-slate-500">Nenhuma compra em andamento.</td></tr>
            </tbody>
          </table>
        </div>

        <section v-else class="mt-3" aria-label="Quadro por etapa">
          <div class="flex gap-3 overflow-x-auto pb-3">
            <div v-for="etapa in ETAPAS_ORDEM" :key="etapa" class="w-72 shrink-0">
              <div class="cartao !p-4">
                <div class="flex items-baseline justify-between gap-2">
                  <h2 class="titulo-secao">{{ resumoEtapa(etapa)?.rotulo ?? etapa }}</h2>
                  <span class="badge" :class="resumoEtapa(etapa)?.travadas ? 'badge-critico' : 'badge-neutro'">{{ colunas[etapa].length }}</span>
                </div>
                <p class="mt-1 text-xs text-slate-600 dark:text-slate-400">
                  Tempo médio: <strong>{{ formatarDias(resumoEtapa(etapa)?.tempoMedioDias) }}</strong>
                  · trava acima de {{ resumoEtapa(etapa)?.limiteDias }} dias
                </p>
              </div>
              <ul class="mt-3 grid gap-3">
                <li v-for="i in colunas[etapa]" :key="i.id" class="cartao !p-4" :class="i.travada ? 'ring-2 ring-red-500/70' : ''">
                  <p class="text-xs font-semibold text-slate-600 dark:text-slate-400">{{ i.numero }} · {{ rotuloModalidade(i.modalidade) }}</p>
                  <p class="mt-1 text-sm font-medium text-slate-900 dark:text-slate-100">{{ i.objeto }}</p>
                  <p class="mt-1 text-xs tabular-nums text-slate-600 dark:text-slate-400">{{ formatarMoeda(i.valorEstimado) }}<span v-if="i.secretariaNome"> · {{ i.secretariaNome }}</span></p>
                  <p class="mt-2 text-xs" :class="i.travada ? 'font-semibold text-red-700 dark:text-red-300' : 'text-slate-600 dark:text-slate-400'">{{ i.mensagem }}</p>
                  <button v-if="podeGerir" type="button" class="botao-vidro mt-3 w-full" :disabled="trabalhando === i.id" @click="avancar(i)">
                    {{ etapa === 'HOMOLOGACAO' ? 'Homologar e concluir' : 'Avançar etapa' }}
                  </button>
                </li>
                <li v-if="!colunas[etapa].length" class="px-1 text-sm text-slate-500 dark:text-slate-400">Nenhuma compra nesta etapa.</li>
              </ul>
            </div>
          </div>
        </section>

        <section v-if="concluidas.length" class="cartao mt-6 !p-0" aria-labelledby="t-concluidas">
          <div class="px-5 pt-5"><h2 id="t-concluidas" class="titulo-secao">Concluídas</h2></div>
          <div class="mt-4 overflow-x-auto">
            <table class="tabela-fiscal">
              <thead><tr><th>Número</th><th>Objeto</th><th>Modalidade</th><th>Estimado</th><th>Homologado</th></tr></thead>
              <tbody>
                <tr v-for="i in concluidas" :key="i.id">
                  <td class="font-medium">{{ i.numero }}</td><td>{{ i.objeto }}</td><td>{{ rotuloModalidade(i.modalidade) }}</td>
                  <td>{{ formatarMoeda(i.valorEstimado) }}</td><td>{{ i.valorHomologado === null ? '—' : formatarMoeda(i.valorHomologado) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>
        <p v-if="dados.truncado" class="mt-3 text-xs text-slate-600 dark:text-slate-400">Mostrando as 200 compras mais relevantes.</p>
      </template>
    </main>
  </div>
</template>
