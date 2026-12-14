<script setup lang="ts">
import AbasFinancas from '@/components/fiscal/AbasFinancas.vue'
import { computed } from 'vue'
import CabecalhoModulo from '@/components/fiscal/CabecalhoModulo.vue'
import BarraProgresso from '@/components/ui/BarraProgresso.vue'
import EstadoModulo from '@/components/fiscal/EstadoModulo.vue'
import DividaAtivaPainel from '@/components/fiscal/DividaAtivaPainel.vue'
import IndicadorFiscal from '@/components/fiscal/IndicadorFiscal.vue'
import { useModuloFiscal } from '@/composables/useModuloFiscal'
import { buscarArrecadacao, buscarDividaAtiva } from '@/services/fiscalService'
import type { ReceitaPorFonte } from '@/types/api'
import { formatarMoeda, formatarMoedaCompacta, formatarPercentual } from '@/utils/format'

const { dados, carregando, erro, vazio, carregar } = useModuloFiscal(() => buscarArrecadacao())
// divida ativa e carregada a parte: municipio sem essa carga continua vendo o resto da arrecadacao (404 = vazio)
const divida = useModuloFiscal(() => buscarDividaAtiva())

const receitas = computed(() => dados.value?.receitas ?? [])
const caixa = computed(() => dados.value?.caixa ?? [])
const obrigacoes = computed(() => dados.value?.obrigacoesAPagar ?? 0)

const soma = (f: (r: ReceitaPorFonte) => number) => receitas.value.reduce((t, r) => t + f(r), 0)
const totais = computed(() => ({
  previsao: soma((r) => r.previsaoAnual),
  meta: soma((r) => r.metaMes),
  mes: soma((r) => r.arrecadadoMes),
  acumulado: soma((r) => r.acumulado),
  anterior: soma((r) => r.acumuladoAnoAnterior),
}))
// divisao protegida: previsao, meta ou ano anterior zerados nao viram NaN/Infinity na tela
const pct = (a: number, b: number) => (b > 0 ? (a / b) * 100 : 0)
const pctMeta = computed(() => pct(totais.value.mes, totais.value.meta))
const varAno = computed(() => (totais.value.anterior > 0 ? pct(totais.value.acumulado, totais.value.anterior) - 100 : 0))
const pctPrevisao = computed(() => pct(totais.value.acumulado, totais.value.previsao))

const saldoTotal = computed(() => caixa.value.reduce((t, c) => t + c.saldo, 0))
const livre = computed(() => caixa.value.filter((c) => !c.vinculado).reduce((t, c) => t + c.saldo, 0))
const disponibilidadeLiquida = computed(() => livre.value - obrigacoes.value)

const sinal = (v: number) => `${v >= 0 ? '+' : ''}${formatarPercentual(v)}`
const tomVar = (v: number) => (v >= 0 ? 'text-emerald-700 dark:text-emerald-300' : 'text-red-700 dark:text-red-300')
</script>

<template>
  <div class="relative min-h-dvh overflow-x-clip">
    <main class="relative w-full px-4 pb-12 pt-4 sm:px-6">
      <AbasFinancas />
      <CabecalhoModulo
        rotulo="Módulo fiscal"
        titulo="Arrecadação & Caixa"
        descricao="Receita arrecadada contra a meta e o ano anterior, e a posição de caixa separando o que é livre do que é vinculado."
        :competencia="dados?.competencia"
      />

      <EstadoModulo v-if="!dados" :carregando="carregando" :erro="erro" :vazio="vazio" @tentar="carregar" />
      <template v-else>

      <section class="mt-6 grid gap-4 sm:grid-cols-2 xl:grid-cols-4" aria-label="Indicadores de arrecadação">
        <IndicadorFiscal
          rotulo="Arrecadado no mês"
          :valor="formatarMoeda(totais.mes)"
          :selo="`${formatarPercentual(pctMeta)} da meta`"
          :tom="pctMeta >= 100 ? 'sucesso' : pctMeta >= 95 ? 'alerta' : 'critico'"
          :apoio="`Meta ${formatarMoedaCompacta(totais.meta)}`"
        />
        <IndicadorFiscal
          rotulo="Acumulado no ano"
          :valor="formatarMoeda(totais.acumulado)"
          :selo="`${sinal(varAno)} vs. ano anterior`"
          :tom="varAno >= 0 ? 'sucesso' : 'critico'"
          :apoio="`${formatarPercentual(pctPrevisao)} da previsão`"
        />
        <IndicadorFiscal rotulo="Saldo de caixa total" :valor="formatarMoeda(saldoTotal)" :apoio="`Livre: ${formatarMoedaCompacta(livre)}`" />
        <IndicadorFiscal
          rotulo="Disponibilidade líquida (livre)"
          :valor="formatarMoeda(disponibilidadeLiquida)"
          :selo="disponibilidadeLiquida >= 0 ? 'Cobre as obrigações' : 'Não cobre as obrigações'"
          :tom="disponibilidadeLiquida >= 0 ? 'sucesso' : 'critico'"
          :apoio="`Obrigações ${formatarMoedaCompacta(obrigacoes)}`"
        />
      </section>

      <section class="cartao mt-6 !p-0" aria-labelledby="t-receita">
        <div class="px-5 pt-5"><h2 id="t-receita" class="titulo-secao">Receita por fonte</h2></div>
        <div class="mt-4 overflow-x-auto">
          <table class="tabela-fiscal">
            <thead>
              <tr>
                <th>Fonte</th><th>Previsão anual</th><th>Meta do mês</th><th>Arrecadado no mês</th><th>% da meta</th>
                <th>Acumulado</th><th>% da previsão</th><th>Var. ano anterior</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="r in receitas" :key="r.fonte">
                <td class="font-medium">{{ r.fonte }}</td>
                <td>{{ formatarMoedaCompacta(r.previsaoAnual) }}</td>
                <td>{{ formatarMoedaCompacta(r.metaMes) }}</td>
                <td>{{ formatarMoeda(r.arrecadadoMes) }}</td>
                <td class="!text-left">
                  <BarraProgresso :valor="pct(r.arrecadadoMes, r.metaMes) / 100" :tom="pct(r.arrecadadoMes, r.metaMes) >= 95 ? 'neutro' : pct(r.arrecadadoMes, r.metaMes) >= 80 ? 'alerta' : 'critico'" :rotulo="`Meta do mês de ${r.fonte}`" />
                </td>
                <td>{{ formatarMoeda(r.acumulado) }}</td>
                <td>{{ formatarPercentual(pct(r.acumulado, r.previsaoAnual)) }}</td>
                <td :class="tomVar((r.acumuladoAnoAnterior > 0 ? pct(r.acumulado, r.acumuladoAnoAnterior) - 100 : 0))">{{ sinal((r.acumuladoAnoAnterior > 0 ? pct(r.acumulado, r.acumuladoAnoAnterior) - 100 : 0)) }}</td>
              </tr>
            </tbody>
            <tfoot>
              <tr>
                <td>Total</td><td>{{ formatarMoedaCompacta(totais.previsao) }}</td><td>{{ formatarMoedaCompacta(totais.meta) }}</td>
                <td>{{ formatarMoeda(totais.mes) }}</td><td>{{ formatarPercentual(pctMeta) }}</td>
                <td>{{ formatarMoeda(totais.acumulado) }}</td><td>{{ formatarPercentual(pctPrevisao) }}</td><td>{{ sinal(varAno) }}</td>
              </tr>
            </tfoot>
          </table>
        </div>
      </section>

      <section class="cartao mt-6 !p-0" aria-labelledby="t-caixa">
        <div class="px-5 pt-5">
          <h2 id="t-caixa" class="titulo-secao">Posição de caixa por origem do recurso</h2>
          <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">Recurso vinculado só pode ser gasto na finalidade; a disponibilidade real do município é a parcela livre menos as obrigações.</p>
        </div>
        <div class="mt-4 overflow-x-auto">
          <table class="tabela-fiscal">
            <thead><tr><th>Origem</th><th>Natureza</th><th>Saldo</th><th>% do caixa</th></tr></thead>
            <tbody>
              <tr v-for="c in caixa" :key="c.origem">
                <td class="font-medium">{{ c.origem }}</td>
                <td><span class="badge" :class="c.vinculado ? 'badge-info' : 'badge-neutro'">{{ c.vinculado ? 'Vinculado' : 'Livre' }}</span></td>
                <td>{{ formatarMoeda(c.saldo) }}</td>
                <td>{{ formatarPercentual(pct(c.saldo, saldoTotal)) }}</td>
              </tr>
            </tbody>
            <tfoot><tr><td>Total em caixa</td><td /><td>{{ formatarMoeda(saldoTotal) }}</td><td>{{ formatarPercentual(100) }}</td></tr></tfoot>
          </table>
        </div>
      </section>

      <DividaAtivaPainel v-if="divida.dados.value" :divida="divida.dados.value" :lancado="dados?.lancadoVsArrecadado ?? null" />
      <section v-else-if="divida.carregando.value" class="cartao mt-10" role="status" aria-live="polite">
        <span class="sr-only">Carregando dívida ativa…</span>
        <div class="mt-4 grid gap-3" aria-hidden="true">
          <div class="h-3 w-1/3 animate-pulse rounded-[2px] bg-slate-200 dark:bg-slate-700" />
          <div class="h-6 w-full animate-pulse rounded-[2px] bg-slate-200 dark:bg-slate-700" />
          <div class="h-3 w-2/3 animate-pulse rounded-[2px] bg-slate-200 dark:bg-slate-700" />
        </div>
      </section>
      <section v-else-if="divida.erro.value" class="cartao mt-10" role="alert">
        <h2 class="titulo-secao">Dívida ativa indisponível</h2>
        <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">Não foi possível consultar a dívida ativa agora.</p>
        <button type="button" class="botao-primario mt-4" @click="divida.carregar()">Tentar novamente</button>
      </section>
      <section v-else class="cartao mt-10">
        <h2 class="titulo-secao">Dívida ativa e inadimplência</h2>
        <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">
          Ainda não há dívida ativa carregada. Envie a planilha em <strong>Carga de Dados</strong> (módulo "Dívida ativa") para ver a inadimplência por tributo, faixa de atraso e bairro.
        </p>
      </section>
      </template>
    </main>
  </div>
</template>
