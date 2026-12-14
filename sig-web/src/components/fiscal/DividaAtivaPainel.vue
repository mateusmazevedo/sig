<script setup lang="ts">
import { computed } from 'vue'
import IndicadorFiscal from '@/components/fiscal/IndicadorFiscal.vue'
import type { DividaAtivaResposta, LancadoVsArrecadado } from '@/types/api'
import { formatarMoeda, formatarMoedaCompacta, formatarPercentual } from '@/utils/format'
import { corFaixa, empilhar, FAIXAS, larguraRelativa, mensagemConcentracao, rotuloFaixa, tomEnvelhecimento, tomInadimplencia } from '@/utils/dividaAtiva'

/**
 * Divida ativa e inadimplencia: indicadores e graficos de concentracao (por faixa de atraso, tributo e bairro).
 * Tudo agregado, sem contribuinte. As barras sao CSS (sem biblioteca) e cada uma traz o valor em texto.
 */
const props = defineProps<{ divida: DividaAtivaResposta; lancado: LancadoVsArrecadado | null }>()

const maiorBairro = computed(() => Math.max(0, ...props.divida.porBairro.map((b) => b.saldoAberto)))
const maiorTributo = computed(() => Math.max(0, ...props.divida.porTributo.map((t) => t.saldoAberto)))
const tributos = computed(() => props.divida.porTributo.map((t) => t.chave))
const linhasEmpilhadas = computed(() => tributos.value.map((t) => ({ tributo: t, faixas: empilhar(props.divida.matriz, t) })))
const mensagem = computed(() => mensagemConcentracao(props.divida.concentracaoTop3Pct, props.divida.porBairro))
const inad = computed(() => props.lancado?.inadimplenciaPct ?? null)
</script>

<template>
  <section aria-labelledby="t-divida" class="mt-10">
    <div class="flex flex-wrap items-end justify-between gap-2">
      <div>
        <h2 id="t-divida" class="titulo-secao">Dívida ativa e inadimplência</h2>
        <p class="mt-1 max-w-3xl text-sm text-slate-600 dark:text-slate-400">
          O que foi lançado e não entrou, e o estoque inscrito em dívida ativa por tributo, tempo de atraso e bairro. Dados agregados, sem identificação de contribuinte.
        </p>
      </div>
    </div>

    <div class="mt-4 grid gap-4 sm:grid-cols-2 xl:grid-cols-4" aria-label="Indicadores de dívida ativa">
      <IndicadorFiscal
        rotulo="Saldo em dívida ativa"
        :valor="formatarMoeda(divida.saldoAberto)"
        :apoio="`${divida.inscricoes.toLocaleString('pt-BR')} inscrições`"
      />
      <IndicadorFiscal
        rotulo="Inadimplência do mês"
        :valor="inad == null ? '—' : formatarPercentual(inad)"
        :selo="inad == null ? 'Lançamento não informado' : inad <= 15 ? 'Sob controle' : inad <= 35 ? 'Atenção' : 'Crítica'"
        :tom="tomInadimplencia(inad)"
        :apoio="lancado ? `${formatarMoedaCompacta(lancado.naoArrecadado)} lançados e não arrecadados` : 'Informe lancado_mes na carga de Arrecadação'"
      />
      <IndicadorFiscal
        rotulo="Recuperação"
        :valor="formatarPercentual(divida.taxaRecuperacaoPct)"
        :apoio="`${formatarMoedaCompacta(divida.recuperado)} recuperados na competência`"
      />
      <IndicadorFiscal
        rotulo="Dívida com mais de 1 ano"
        :valor="formatarPercentual(divida.acima365Pct)"
        :selo="divida.acima365Pct <= 20 ? 'Recente' : divida.acima365Pct <= 40 ? 'Envelhecendo' : 'Risco de prescrição'"
        :tom="tomEnvelhecimento(divida.acima365Pct)"
        apoio="do saldo em aberto"
      />
    </div>

    <div v-if="lancado" class="cartao mt-6" aria-labelledby="t-lancado">
      <h3 id="t-lancado" class="titulo-secao">Lançado vs. arrecadado no mês</h3>
      <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">Só as fontes com lançamento informado (IPTU, ISS, ITBI…).</p>
      <div class="mt-4 space-y-3">
        <div>
          <div class="flex justify-between text-sm"><span>Lançado</span><span class="tabular-nums font-medium">{{ formatarMoeda(lancado.lancado) }}</span></div>
          <div class="mt-1 h-3 rounded-[2px] bg-slate-200 dark:bg-slate-700"><div class="h-3 rounded-[2px] bg-slate-500" style="width: 100%" /></div>
        </div>
        <div>
          <div class="flex justify-between text-sm"><span>Arrecadado</span><span class="tabular-nums font-medium">{{ formatarMoeda(lancado.arrecadado) }}</span></div>
          <div class="mt-1 h-3 rounded-[2px] bg-slate-200 dark:bg-slate-700">
            <div class="h-3 rounded-[2px] bg-emerald-500 transition-all duration-500" :style="{ width: `${larguraRelativa(lancado.arrecadado, lancado.lancado)}%` }" />
          </div>
        </div>
      </div>
    </div>

    <div class="mt-6 grid gap-6 lg:grid-cols-2">
      <div class="cartao" aria-labelledby="t-faixa">
        <h3 id="t-faixa" class="titulo-secao">Saldo por tempo de atraso</h3>
        <div class="mt-4 flex h-6 overflow-hidden rounded-[2px] bg-slate-200 dark:bg-slate-700" role="img"
          :aria-label="`Distribuição do saldo por faixa de atraso: ${divida.porFaixa.map((f) => `${rotuloFaixa(f.chave)} ${formatarPercentual(f.participacaoPct)}`).join(', ')}`">
          <div v-for="f in divida.porFaixa" :key="f.chave" :class="corFaixa(f.chave)" :style="{ width: `${f.participacaoPct}%` }" :title="rotuloFaixa(f.chave)" />
        </div>
        <ul class="mt-4 space-y-2">
          <li v-for="f in divida.porFaixa" :key="f.chave" class="flex items-center justify-between gap-3 text-sm">
            <span class="flex items-center gap-2"><span class="h-3 w-3 rounded-sm" :class="corFaixa(f.chave)" aria-hidden="true" />{{ rotuloFaixa(f.chave) }}</span>
            <span class="tabular-nums text-slate-700 dark:text-slate-300">{{ formatarMoedaCompacta(f.saldoAberto) }} · {{ formatarPercentual(f.participacaoPct) }}</span>
          </li>
        </ul>
      </div>

      <div class="cartao" aria-labelledby="t-tributo">
        <h3 id="t-tributo" class="titulo-secao">Inadimplência por tributo</h3>
        <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">Saldo em aberto de cada tributo, já separado por tempo de atraso.</p>
        <ul class="mt-4 space-y-4">
          <li v-for="l in linhasEmpilhadas" :key="l.tributo">
            <div class="flex items-baseline justify-between text-sm">
              <span class="font-medium">{{ l.tributo }}</span>
              <span class="tabular-nums text-slate-700 dark:text-slate-300">
                {{ formatarMoedaCompacta(divida.porTributo.find((t) => t.chave === l.tributo)?.saldoAberto ?? 0) }}
                · recuperação {{ formatarPercentual(divida.porTributo.find((t) => t.chave === l.tributo)?.recuperacaoPct ?? 0) }}
              </span>
            </div>
            <div class="mt-1 h-4 rounded-[2px] bg-slate-200 dark:bg-slate-700" :style="{ width: `${larguraRelativa(divida.porTributo.find((t) => t.chave === l.tributo)?.saldoAberto ?? 0, maiorTributo)}%` }">
              <div class="flex h-4 overflow-hidden rounded-[2px]">
                <div v-for="f in l.faixas" :key="f.valor" :class="f.barra" :style="{ width: `${f.pct}%` }" :title="`${f.rotulo}: ${formatarMoedaCompacta(f.saldo)}`" />
              </div>
            </div>
          </li>
        </ul>
        <p class="mt-4 flex flex-wrap gap-x-4 gap-y-1 text-xs text-slate-600 dark:text-slate-400">
          <span v-for="f in FAIXAS" :key="f.valor" class="flex items-center gap-1.5"><span class="h-2.5 w-2.5 rounded-sm" :class="f.barra" aria-hidden="true" />{{ f.rotulo }}</span>
        </p>
      </div>
    </div>

    <div class="cartao mt-6" aria-labelledby="t-bairro">
      <div class="flex flex-wrap items-baseline justify-between gap-2">
        <h3 id="t-bairro" class="titulo-secao">Concentração por bairro / região</h3>
        <span class="badge" :class="divida.concentracaoTop3Pct > 60 ? 'badge-alerta' : 'badge-neutro'">3 maiores: {{ formatarPercentual(divida.concentracaoTop3Pct) }}</span>
      </div>
      <p class="mt-1 text-sm text-slate-600 dark:text-slate-400">{{ mensagem }}</p>
      <ul class="mt-4 space-y-3">
        <li v-for="b in divida.porBairro" :key="b.chave">
          <div class="flex items-baseline justify-between gap-3 text-sm">
            <span class="font-medium">{{ b.chave }}</span>
            <span class="tabular-nums text-slate-700 dark:text-slate-300">{{ formatarMoedaCompacta(b.saldoAberto) }} · {{ formatarPercentual(b.participacaoPct) }}</span>
          </div>
          <div class="mt-1 h-2.5 rounded-[2px] bg-slate-200 dark:bg-slate-700">
            <div class="h-2.5 rounded-[2px] bg-primary" :style="{ width: `${larguraRelativa(b.saldoAberto, maiorBairro)}%` }" />
          </div>
        </li>
      </ul>
    </div>
  </section>
</template>
