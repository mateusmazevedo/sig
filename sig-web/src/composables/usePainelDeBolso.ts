import { useDocumentVisibility, useOnline } from '@vueuse/core'
import { onMounted, onUnmounted, ref, watch } from 'vue'
import { ApiError } from '@/services/api'
import { buscarAlertasAntiGaveta, buscarDashboardResumo, buscarLrf, buscarResumoAntiGaveta } from '@/services/painelService'
import type { AlertasAntiGaveta, DashboardResumo, LrfResumo, ResumoAntiGaveta } from '@/types/api'

/** Mesmo canal do vite.config.ts (workbox broadcastUpdate). */
const CANAL_SW = 'sig-api-updates'
const ROTA_DO_PAINEL = /\/api\/v1\/(contratos\/alertas|dashboard\/resumo|executivo\/lrf|escalonamento\/resumo)/

/**
 * Dados do Painel de Bolso, com carregamento independente por bloco (se o LRF falhar, o resumo
 * continua na tela). A LRF vem da apuracao real; o resumo traz risco de paralisacao e volume de despachos.
 * Com o service worker em StaleWhileRevalidate a primeira resposta pode ser a do cache; quando o SW
 * descobre um dado mais novo ele avisa por BroadcastChannel e recarregamos em silencio. Tambem recarrega
 * ao voltar a ter internet e ao reabrir o app.
 */
export function usePainelDeBolso() {
  const lrf = ref<LrfResumo | null>(null)
  const resumo = ref<DashboardResumo | null>(null)
  const carregando = ref(true)
  const erroLrf = ref(false)
  /** 404 da LRF: o municipio ainda nao tem apuracao. Nao e falha: e um estado vazio. */
  const semLrf = ref(false)
  const erroResumo = ref(false)
  const antiGaveta = ref<AlertasAntiGaveta | null>(null)
  /** So contagens: continua na tela quando a lista nominal nao esta disponivel (ex.: offline). */
  const antiGavetaResumo = ref<ResumoAntiGaveta | null>(null)
  const erroAntiGaveta = ref(false)
  const ultimaAtualizacao = ref<Date | null>(null)

  const online = useOnline()
  const visibilidade = useDocumentVisibility()

  async function carregar(silencioso = false) {
    if (!silencioso) carregando.value = true
    const [rLrf, rResumo, rAntiGaveta, rAntiGavetaResumo] = await Promise.allSettled([
      buscarLrf(silencioso),
      buscarDashboardResumo(silencioso),
      buscarAlertasAntiGaveta(silencioso),
      buscarResumoAntiGaveta(silencioso),
    ])
    if (rAntiGaveta.status === 'fulfilled') antiGaveta.value = rAntiGaveta.value
    if (rAntiGavetaResumo.status === 'fulfilled') antiGavetaResumo.value = rAntiGavetaResumo.value
    erroAntiGaveta.value = rAntiGaveta.status === 'rejected' && !antiGaveta.value

    if (rLrf.status === 'fulfilled') lrf.value = rLrf.value
    else if (semLrf.value) lrf.value = null
    if (rResumo.status === 'fulfilled') resumo.value = rResumo.value
    semLrf.value = rLrf.status === 'rejected' && rLrf.reason instanceof ApiError && rLrf.reason.status === 404
    erroLrf.value = rLrf.status === 'rejected' && !lrf.value && !semLrf.value
    erroResumo.value = rResumo.status === 'rejected' && !resumo.value
    if (rLrf.status === 'fulfilled' || semLrf.value || rResumo.status === 'fulfilled') ultimaAtualizacao.value = new Date()
    carregando.value = false
  }

  let canal: BroadcastChannel | null = null

  onMounted(() => {
    void carregar()
    if (typeof BroadcastChannel !== 'undefined') {
      canal = new BroadcastChannel(CANAL_SW)
      canal.onmessage = (e: MessageEvent) => {
        if (e.data?.type === 'CACHE_UPDATED' && ROTA_DO_PAINEL.test(String(e.data.payload?.updatedURL))) {
          void carregar(true)
        }
      }
    }
  })
  onUnmounted(() => canal?.close())

  watch(online, (voltou) => voltou && void carregar(true))
  watch(visibilidade, (v) => v === 'visible' && online.value && void carregar(true))

  return { lrf, resumo, antiGaveta, antiGavetaResumo, erroAntiGaveta, carregando, erroLrf, semLrf, erroResumo, ultimaAtualizacao, online, carregar }
}
