<script setup lang="ts">
import AbasFinancas from '@/components/fiscal/AbasFinancas.vue'
import { computed } from 'vue'
import CabecalhoModulo from '@/components/fiscal/CabecalhoModulo.vue'
import EstadoModulo from '@/components/fiscal/EstadoModulo.vue'
import IndicadorFiscal from '@/components/fiscal/IndicadorFiscal.vue'
import { useModuloFiscal } from '@/composables/useModuloFiscal'
import { buscarExecucao } from '@/services/fiscalService'
import type { ExecucaoSecretaria } from '@/types/api'
import { formatarMoeda, formatarMoedaCompacta, formatarPercentual } from '@/utils/format'

const { dados, carregando, erro, vazio, carregar } = useModuloFiscal(() => buscarExecucao())

const secretarias = computed(() => dados.value?.secretarias ?? [])
const minimos = computed(() => dados.value?.minimos ?? [])

const soma = (f: (r: ExecucaoSecretaria) => number) => secretarias.value.reduce((t, r) => t + f(r), 0)
const totais = computed(() => ({
  dotacao: soma((r) => r.dotacaoAtualizada),
  empenhado: soma((r) => r.empenhado),
  liquidado: soma((r) => r.liquidado),
  pago: soma((r) => r.pago),
}))
const pct = (a: number, b: number) => (b > 0 ? (a / b) * 100 : 0)

/** Ritmo = pago sobre a dotacao. Em novembro, abaixo de 60% sinaliza dotacao que nao vai ser executada. */
function ritmo(pago: number, dotacao: number): { rotulo: string; classe: string } {
  const p = pct(pago, dotacao)
  if (p >= 75) return { rotulo: 'No ritmo', classe: 'badge-sucesso' }
  if (p >= 60) return { rotulo: 'Atenção', classe: 'badge-alerta' }
  return { rotulo: 'Baixa execução', classe: 'badge-critico' }
}
</script>

<template>
  <div class="relative min-h-dvh overflow-x-clip">
    <main class="relative w-full px-4 pb-12 pt-4 sm:px-6">
      <AbasFinancas />
      <CabecalhoModulo
        rotulo="Módulo fiscal"
        titulo="Execução Orçamentária"
        descricao="A despesa em seus três estágios (empenho, liquidação e pagamento) contra a dotação atualizada, por secretaria, e os pisos constitucionais."
        :competencia="dados?.competencia"
      />

      <EstadoModulo v-if="!dados" :carregando="carregando" :erro="erro" :vazio="vazio" @tentar="carregar" />
      <template v-else>

      <section class="mt-6 grid gap-4 sm:grid-cols-2 xl:grid-cols-4" aria-label="Indicadores da execução">
        <IndicadorFiscal rotulo="Dotação atualizada" :valor="formatarMoeda(totais.dotacao)" apoio="Orçamento autorizado no ano" />
        <IndicadorFiscal rotulo="Empenhado" :valor="formatarMoeda(totais.empenhado)" :selo="formatarPercentual(pct(totais.empenhado, totais.dotacao))" apoio="da dotação" />
        <IndicadorFiscal rotulo="Liquidado" :valor="formatarMoeda(totais.liquidado)" :selo="formatarPercentual(pct(totais.liquidado, totais.dotacao))" apoio="da dotação" />
        <IndicadorFiscal
          rotulo="Pago"
          :valor="formatarMoeda(totais.pago)"
          :selo="formatarPercentual(pct(totais.pago, totais.dotacao))"
          :tom="ritmo(totais.pago, totais.dotacao).classe.replace('badge-', '') as 'sucesso' | 'alerta' | 'critico'"
          :apoio="`A pagar: ${formatarMoedaCompacta(totais.liquidado - totais.pago)}`"
        />
      </section>

      <section class="cartao mt-6 !p-0" aria-labelledby="t-exec">
        <div class="px-5 pt-5"><h2 id="t-exec" class="titulo-secao">Despesa por secretaria</h2></div>
        <div class="mt-4 overflow-x-auto">
          <table class="tabela-fiscal">
            <thead>
              <tr>
                <th>Secretaria</th><th>Dotação atualizada</th><th>Empenhado</th><th>Liquidado</th><th>Pago</th>
                <th>Saldo a empenhar</th><th>% pago</th><th>Ritmo</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="e in secretarias" :key="e.secretaria">
                <td class="font-medium">{{ e.secretaria }}</td>
                <td>{{ formatarMoeda(e.dotacaoAtualizada) }}</td>
                <td>{{ formatarMoeda(e.empenhado) }}</td>
                <td>{{ formatarMoeda(e.liquidado) }}</td>
                <td>{{ formatarMoeda(e.pago) }}</td>
                <td>{{ formatarMoeda(e.dotacaoAtualizada - e.empenhado) }}</td>
                <td>{{ formatarPercentual(pct(e.pago, e.dotacaoAtualizada)) }}</td>
                <td><span class="badge" :class="ritmo(e.pago, e.dotacaoAtualizada).classe">{{ ritmo(e.pago, e.dotacaoAtualizada).rotulo }}</span></td>
              </tr>
            </tbody>
            <tfoot>
              <tr>
                <td>Total</td><td>{{ formatarMoeda(totais.dotacao) }}</td><td>{{ formatarMoeda(totais.empenhado) }}</td>
                <td>{{ formatarMoeda(totais.liquidado) }}</td><td>{{ formatarMoeda(totais.pago) }}</td>
                <td>{{ formatarMoeda(totais.dotacao - totais.empenhado) }}</td><td>{{ formatarPercentual(pct(totais.pago, totais.dotacao)) }}</td><td />
              </tr>
            </tfoot>
          </table>
        </div>
      </section>

      <section class="mt-6 grid gap-4 lg:grid-cols-2" aria-label="Pisos constitucionais">
        <div v-for="m in minimos" :key="m.area" class="cartao !p-5">
          <p class="text-xs font-semibold uppercase tracking-wide text-slate-600 dark:text-slate-300">{{ m.fundamento }}</p>
          <h2 class="mt-1 text-base font-semibold text-slate-900 dark:text-slate-100">{{ m.area }}</h2>
          <div class="mt-3 flex items-baseline justify-between gap-3">
            <p class="text-2xl font-semibold tabular-nums text-slate-900 dark:text-slate-50">{{ formatarPercentual(m.aplicadoPct) }}</p>
            <span class="badge" :class="m.aplicadoPct >= m.minimoPct ? 'badge-sucesso' : 'badge-critico'">
              {{ m.aplicadoPct >= m.minimoPct ? 'Piso cumprido' : 'Abaixo do piso' }}
            </span>
          </div>
          <div class="mt-3 h-2 rounded-full bg-slate-200 dark:bg-slate-700" role="img" :aria-label="`Aplicado ${m.aplicadoPct}% para piso de ${m.minimoPct}%`">
            <div class="h-2 rounded-full" :class="m.aplicadoPct >= m.minimoPct ? 'bg-emerald-600' : 'bg-red-600'" :style="{ width: `${Math.min(100, (m.aplicadoPct / (m.minimoPct * 1.5)) * 100)}%` }" />
          </div>
          <p class="mt-2 text-sm text-slate-600 dark:text-slate-400">Piso de {{ formatarPercentual(m.minimoPct) }} da receita de impostos e transferências.</p>
        </div>
      </section>
      </template>
    </main>
  </div>
</template>
