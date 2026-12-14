<script setup lang="ts">
import AbasFinancas from '@/components/fiscal/AbasFinancas.vue'
import { computed } from 'vue'
import CabecalhoModulo from '@/components/fiscal/CabecalhoModulo.vue'
import EstadoModulo from '@/components/fiscal/EstadoModulo.vue'
import IndicadorFiscal from '@/components/fiscal/IndicadorFiscal.vue'
import { useModuloFiscal } from '@/composables/useModuloFiscal'
import BotaoExportarPdf from '@/components/ui/BotaoExportarPdf.vue'
import BarraProgresso from '@/components/ui/BarraProgresso.vue'
import { buscarFolha, ROTAS_FISCAL } from '@/services/fiscalService'
import { formatarMoeda, formatarMoedaCompacta, formatarPercentual } from '@/utils/format'

const { dados, carregando, erro, vazio, carregar } = useModuloFiscal(() => buscarFolha())

const folha = computed(() => dados.value?.secretarias ?? [])
const vinculos = computed(() => dados.value?.vinculos ?? [])
const pessoal = computed(() => dados.value?.pessoal ?? null)

const totais = computed(() => ({
  servidores: folha.value.reduce((t, f) => t + f.servidores, 0),
  bruto: folha.value.reduce((t, f) => t + f.bruto, 0),
  encargos: folha.value.reduce((t, f) => t + f.encargos, 0),
  liquido: folha.value.reduce((t, f) => t + f.liquido, 0),
  anterior: folha.value.reduce((t, f) => t + f.brutoMesAnterior, 0),
}))
const dividir = (a: number, b: number) => (b > 0 ? a / b : 0)
const variacao = (atual: number, anterior: number) => (anterior > 0 ? (atual / anterior - 1) * 100 : 0)
const sinal = (v: number) => `${v >= 0 ? '+' : ''}${formatarPercentual(v)}`
const tomVar = (v: number) => (v > 2 ? 'text-red-700 dark:text-red-300' : 'text-slate-800 dark:text-slate-200')
const qtd = new Intl.NumberFormat('pt-BR')

/** Pessoal/RCL contra a regua da LRF (os tres limites ja vem em % da RCL). Sem apuracao: nao inventa situacao. */
const situacao = computed(() => {
  const p = pessoal.value
  if (!p) return null
  if (p.percentual >= p.limitePct) return { rotulo: 'Limite excedido', tom: 'critico' as const }
  if (p.percentual >= p.prudencialPct) return { rotulo: 'Limite prudencial', tom: 'critico' as const }
  if (p.percentual >= p.alertaPct) return { rotulo: 'Em alerta', tom: 'alerta' as const }
  return { rotulo: 'Regular', tom: 'sucesso' as const }
})
const totalVinculos = computed(() => vinculos.value.reduce((t, v) => t + v.servidores, 0))
</script>

<template>
  <div class="relative min-h-dvh overflow-x-clip">
    <main class="relative w-full px-4 pb-12 pt-4 sm:px-6">
      <AbasFinancas />
      <CabecalhoModulo
        rotulo="Módulo fiscal"
        titulo="Folha de Pagamento"
        descricao="Custo da folha da competência por secretaria e por vínculo, a variação sobre o mês anterior e a despesa de pessoal frente ao limite da LRF."
        :competencia="dados?.competencia"
      >
        <template #acoes>
          <BotaoExportarPdf v-if="dados" :rota="ROTAS_FISCAL.folha + '/exportar'" :params="{ competencia: dados.competencia.slice(0, 7) }" nome-padrao="folha-de-pagamento.pdf" />
        </template>
      </CabecalhoModulo>

      <EstadoModulo v-if="!dados" :carregando="carregando" :erro="erro" :vazio="vazio" @tentar="carregar" />
      <template v-else>

      <section class="mt-6 grid gap-4 sm:grid-cols-2 xl:grid-cols-4" aria-label="Indicadores da folha">
        <IndicadorFiscal
          rotulo="Folha bruta do mês"
          :valor="formatarMoeda(totais.bruto)"
          :selo="`${sinal(variacao(totais.bruto, totais.anterior))} vs. mês anterior`"
          :tom="variacao(totais.bruto, totais.anterior) > 2 ? 'alerta' : 'neutro'"
        />
        <IndicadorFiscal rotulo="Encargos patronais" :valor="formatarMoeda(totais.encargos)" :apoio="`${formatarPercentual(dividir(totais.encargos, totais.bruto) * 100)} da folha bruta`" />
        <IndicadorFiscal rotulo="Folha líquida" :valor="formatarMoeda(totais.liquido)" :apoio="`${qtd.format(totais.servidores)} servidores na folha`" />
        <IndicadorFiscal
          v-if="pessoal && situacao"
          rotulo="Pessoal / RCL (12 meses)"
          :valor="formatarPercentual(pessoal.percentual)"
          :selo="situacao.rotulo"
          :tom="situacao.tom"
          :apoio="`Limite ${formatarPercentual(pessoal.limitePct)} · alerta ${formatarPercentual(pessoal.alertaPct)}`"
        />
        <IndicadorFiscal v-else rotulo="Pessoal / RCL (12 meses)" valor="Sem apuração" apoio="A LRF deste município ainda não foi apurada" />
      </section>

      <section class="cartao mt-6 !p-0" aria-labelledby="t-folha">
        <div class="px-5 pt-5"><h2 id="t-folha" class="titulo-secao">Folha por secretaria</h2></div>
        <div class="mt-4 overflow-x-auto">
          <table class="tabela-fiscal">
            <thead>
              <tr><th>Secretaria</th><th>Servidores</th><th>Bruto</th><th>Peso no bruto</th><th>Encargos</th><th>Líquido</th><th>Custo médio</th><th>Var. mês anterior</th></tr>
            </thead>
            <tbody>
              <tr v-for="f in folha" :key="f.secretaria">
                <td class="font-medium">{{ f.secretaria }}</td>
                <td>{{ qtd.format(f.servidores) }}</td>
                <td>{{ formatarMoeda(f.bruto) }}</td>
                <td class="!text-left"><BarraProgresso :valor="dividir(f.bruto, totais.bruto)" :rotulo="`Peso de ${f.secretaria} no bruto`" /></td>
                <td>{{ formatarMoeda(f.encargos) }}</td>
                <td>{{ formatarMoeda(f.liquido) }}</td>
                <td>{{ formatarMoeda(dividir(f.bruto + f.encargos, f.servidores)) }}</td>
                <td :class="tomVar(variacao(f.bruto, f.brutoMesAnterior))">{{ sinal(variacao(f.bruto, f.brutoMesAnterior)) }}</td>
              </tr>
            </tbody>
            <tfoot>
              <tr>
                <td>Total</td><td>{{ qtd.format(totais.servidores) }}</td><td>{{ formatarMoeda(totais.bruto) }}</td>
                <td></td><td>{{ formatarMoeda(totais.encargos) }}</td><td>{{ formatarMoeda(totais.liquido) }}</td>
                <td>{{ formatarMoeda(dividir(totais.bruto + totais.encargos, totais.servidores)) }}</td>
                <td>{{ sinal(variacao(totais.bruto, totais.anterior)) }}</td>
              </tr>
            </tfoot>
          </table>
        </div>
      </section>

      <section class="cartao mt-6 !p-0" aria-labelledby="t-vinculo">
        <div class="px-5 pt-5"><h2 id="t-vinculo" class="titulo-secao">Composição por vínculo</h2></div>
        <div class="mt-4 overflow-x-auto">
          <table class="tabela-fiscal">
            <thead><tr><th>Vínculo</th><th>Servidores</th><th>% do quadro</th><th>Bruto</th><th>Média por servidor</th></tr></thead>
            <tbody>
              <tr v-for="v in vinculos" :key="v.vinculo">
                <td class="font-medium">{{ v.vinculo }}</td>
                <td>{{ qtd.format(v.servidores) }}</td>
                <td class="!text-left"><BarraProgresso :valor="dividir(v.servidores, totalVinculos)" :rotulo="`Participação de ${v.vinculo}`" /></td>
                <td>{{ formatarMoeda(v.bruto) }}</td>
                <td>{{ formatarMoedaCompacta(dividir(v.bruto, v.servidores)) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
      </template>
    </main>
  </div>
</template>
