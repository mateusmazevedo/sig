<script setup lang="ts">
import { ref } from 'vue'
import { baixarPdf, mensagemDeFalhaDoDownload } from '@/services/downloadService'
import { useNotificationStore } from '@/stores/notificationStore'

/**
 * Acao secundaria "Exportar PDF": chama a rota de exportacao do backend (autenticada) e entrega o arquivo.
 * O PDF sai com o escopo do municipio do usuario; este botao nao sabe nada de dados, so da rota.
 */
const props = withDefaults(
  defineProps<{
    /** Rota de exportacao, ex.: /api/v1/contratos/exportar */
    rota: string
    params?: Record<string, string | undefined>
    nomePadrao?: string
    rotulo?: string
    desabilitado?: boolean
    /** destaque: botao cheio, para a acao principal da tela (ex.: Briefing Executivo). */
    destaque?: boolean
    /** escudo: acao de auditoria (Dossie TCE) em vez do icone padrao de download. */
    icone?: 'download' | 'escudo'
  }>(),
  { rotulo: 'Exportar PDF', nomePadrao: 'relatorio.pdf', desabilitado: false, destaque: false, icone: 'download', params: undefined },
)

const baixando = ref(false)
const notificacoes = useNotificationStore()

async function baixar() {
  if (baixando.value) return
  baixando.value = true
  try {
    await baixarPdf(props.rota, props.params, props.nomePadrao)
  } catch (e) {
    notificacoes.erro(mensagemDeFalhaDoDownload(e), 'Exportação')
  } finally {
    baixando.value = false
  }
}
</script>

<template>
  <button
    type="button"
    class="shrink-0"
    :class="destaque ? 'inline-flex min-h-11 items-center justify-center gap-2 rounded-xl bg-white px-4 text-sm font-semibold text-slate-900 shadow-md ring-1 ring-black/10 transition hover:bg-slate-100 active:scale-[0.98] disabled:opacity-60' : 'botao-vidro'"
    :disabled="desabilitado || baixando" :aria-busy="baixando" @click="baixar">
    <svg class="h-4 w-4 shrink-0" :class="destaque ? 'text-slate-700' : 'text-slate-500 dark:text-slate-400'" viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
      <template v-if="icone === 'escudo'">
        <path d="M10 2.5 4 4.8v4.6c0 3.7 2.4 6.7 6 8.1 3.6-1.4 6-4.4 6-8.1V4.8L10 2.5Z" />
        <path d="m7.5 10 1.8 1.8L12.8 8" />
      </template>
      <path v-else d="M10 3v9m0 0-3.5-3.5M10 12l3.5-3.5M4 15.5h12" />
    </svg>
    {{ baixando ? (icone === 'escudo' ? 'Gerando dossiê…' : 'Gerando PDF…') : rotulo }}
  </button>
</template>
