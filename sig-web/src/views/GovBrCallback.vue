<script setup lang="ts">
/**
 * Retorno do Gov.br (?code&state). Entrega os dois ao backend e AGUARDA a consolidacao: troca do code, autorizacao
 * do lote, envio ao Gov.br e validacao do PKCS#7 (assinatura + cadeia ICP-Brasil). So com todos os documentos
 * ASSINADOS mostra o toast de sucesso; falha parcial ou total aparece como erro, com o motivo de cada processo.
 */
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError } from '@/services/api'
import { consolidarAssinatura, consumirRetorno, motivoDaAssinatura } from '@/services/govbrService'
import { useNotificationStore } from '@/stores/notificationStore'

const route = useRoute()
const router = useRouter()
const avisos = useNotificationStore()
const estado = ref<'processando' | 'erro'>('processando')
const mensagem = ref('')
const detalhes = ref<string[]>([])

function falhar(texto: string, itens: string[] = []) {
  mensagem.value = texto
  detalhes.value = itens
  estado.value = 'erro'
}

async function concluir() {
  const code = String(route.query.code ?? '')
  const state = String(route.query.state ?? '')
  if (route.query.error || !code || !state) {
    falhar(route.query.error ? 'A autorização no Gov.br foi cancelada ou negada.' : 'Retorno do Gov.br incompleto.')
    return
  }
  try {
    const lote = await consolidarAssinatura(code, state)
    const assinados = lote.itens.filter((i) => i.estado === 'ASSINADO')
    if (assinados.length === lote.itens.length && assinados.length > 0) {
      avisos.sucesso(assinados.length === 1 ? 'Documento assinado com certificado ICP-Brasil' : `${assinados.length} documentos assinados com certificado ICP-Brasil`, 'Assinatura')
      // volta ao processo ja na Trilha de Auditoria, para o gestor ver a propria assinatura
      const volta = consumirRetorno()
      await router.replace(volta ? `${volta}${volta.includes('?') ? '&' : '?'}trilha=1` : { name: 'despachos' })
      return
    }
    const falhos = lote.itens.filter((i) => i.estado !== 'ASSINADO')
    falhar(
      assinados.length ? `${assinados.length} de ${lote.itens.length} documentos foram assinados; os demais não.` : 'Nenhum documento foi assinado.',
      falhos.map((i) => `${i.numero}: ${motivoDaAssinatura(i.motivo)}`),
    )
  } catch (e) {
    falhar(
      e instanceof ApiError && e.status === 403
        ? 'O retorno do Gov.br não pôde ser validado (expirado, inválido ou de outro lote). Inicie a assinatura de novo.'
        : e instanceof ApiError && e.status === 503
          ? 'O Gov.br não está configurado neste ambiente.'
          : e instanceof ApiError && e.status === 502
            ? 'O Gov.br recusou a autorização ou não respondeu. Tente de novo.'
            : e instanceof ApiError && e.status === 422
              ? 'Este lote já foi processado e não pode ser enviado de novo.'
              : 'Não foi possível concluir a assinatura. Tente de novo.',
    )
  }
}
onMounted(concluir)
</script>

<template>
  <main class="w-full px-4 pt-8 sm:px-6">
    <div v-if="estado === 'processando'" class="max-w-lg border border-slate-300 p-6 dark:border-slate-700" aria-busy="true" role="status">
      <h1 class="titulo-secao">Concluindo a assinatura…</h1>
      <p class="mt-2 text-sm text-slate-600 dark:text-slate-400">Validando a assinatura e a cadeia de certificação ICP-Brasil. Não feche esta página.</p>
    </div>
    <div v-else class="max-w-lg border border-slate-300 border-l-4 !border-l-red-700 p-6 dark:border-slate-700" role="alert">
      <h1 class="titulo-secao">Assinatura não concluída</h1>
      <p class="mt-2 text-sm text-slate-700 dark:text-slate-300">{{ mensagem }}</p>
      <ul v-if="detalhes.length" class="mt-2 list-disc pl-5 text-sm text-slate-700 dark:text-slate-300">
        <li v-for="d in detalhes" :key="d">{{ d }}</li>
      </ul>
      <RouterLink :to="{ name: 'processos' }" class="botao-vidro mt-4 inline-flex">Ir para Processos</RouterLink>
    </div>
  </main>
</template>
