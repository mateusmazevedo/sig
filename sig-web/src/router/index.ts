import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/authStore'
import type { Papel } from '@/types/api'
import {
  PAPEIS_ADMIN,
  PAPEIS_LICITACOES,
  PAPEIS_SIMULADOR,
  PAPEIS_ARRECADACAO,
  PAPEIS_COMPROVANTES,
  PAPEIS_CONTRATOS,
  PAPEIS_DESPACHO,
  PAPEIS_FISCAL,
  PAPEIS_FOLHA_SERVIDOR,
  PAPEIS_ALMOX_LER,
  PAPEIS_GESTAO,
  PAPEIS_IMPORTACAO,
} from './papeis'

declare module 'vue-router' {
  interface RouteMeta {
    publica?: boolean
    /** Papeis que podem abrir a rota (qualquer um deles basta). */
    papeis?: Papel[]
    titulo?: string
    mensagem?: string
  }
}

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    // tela de entrada: fica FORA da casca autenticada (sem barra de navegacao)
    { path: '/login', name: 'login', component: () => import('@/views/Login.vue'), meta: { publica: true } },

    // previa TEMPORARIA das marcas "S" (nao substitui o logo oficial): publica, sem sessao
    { path: '/marca-preview', name: 'marca-preview', component: () => import('@/views/MarcaPreview.vue'), meta: { publica: true } },

    // tudo que exige sessao entra na casca com a barra de navegacao
    {
      path: '/',
      component: () => import('@/components/layout/LayoutAutenticado.vue'),
      children: [
        { path: '', name: 'painel', component: () => import('@/views/DashboardPrefeito.vue'), meta: { papeis: PAPEIS_GESTAO } },
        {
          path: 'contratos',
          name: 'contratos',
          component: () => import('@/views/ContratosLista.vue'),
          meta: { papeis: PAPEIS_CONTRATOS },
        },
        {
          path: 'contratos/:id',
          name: 'contrato',
          component: () => import('@/views/ContratoDetalhe.vue'),
          meta: { papeis: PAPEIS_CONTRATOS },
        },
        {
          path: 'comprovantes',
          name: 'comprovantes',
          component: () => import('@/views/ComprovantesView.vue'),
          meta: { papeis: PAPEIS_COMPROVANTES },
        },
        {
          path: 'despachos',
          name: 'despachos',
          component: () => import('@/components/despacho/ModoDespacho.vue'),
          meta: { papeis: PAPEIS_DESPACHO },
        },
        {
          path: 'processos',
          name: 'processos',
          component: () => import('@/views/ProcessosLista.vue'),
          meta: { papeis: PAPEIS_DESPACHO },
        },
        {
          path: 'processos/:id',
          name: 'processo',
          component: () => import('@/views/ProcessoDetalhe.vue'),
          meta: { papeis: PAPEIS_DESPACHO },
        },
        {
          // retorno do Gov.br: ?code&state (o redirect_uri do municipio aponta para ca)
          path: 'govbr/callback',
          name: 'govbr-callback',
          component: () => import('@/views/GovBrCallback.vue'),
          meta: { papeis: ['PREFEITO', 'MASTER'] as Papel[] },
        },
        {
          path: 'arrecadacao',
          name: 'arrecadacao',
          component: () => import('@/views/fiscal/ArrecadacaoCaixa.vue'),
          meta: { papeis: PAPEIS_ARRECADACAO },
        },
        {
          path: 'execucao-orcamentaria',
          name: 'execucao',
          component: () => import('@/views/fiscal/ExecucaoOrcamentaria.vue'),
          meta: { papeis: PAPEIS_FISCAL },
        },
        {
          path: 'folha-de-pagamento',
          name: 'folha',
          component: () => import('@/views/fiscal/FolhaPagamento.vue'),
          meta: { papeis: PAPEIS_FISCAL },
        },
        {
          path: 'almoxarifado',
          name: 'almoxarifado',
          component: () => import('@/views/Almoxarifado.vue'),
          meta: { papeis: PAPEIS_ALMOX_LER },
        },
        {
          path: 'patrimonio',
          name: 'patrimonio',
          component: () => import('@/views/Patrimonio.vue'),
          meta: { papeis: PAPEIS_ALMOX_LER },
        },
        {
          path: 'folha-por-servidor',
          name: 'folha-servidores',
          component: () => import('@/views/fiscal/FolhaServidores.vue'),
          meta: { papeis: PAPEIS_FOLHA_SERVIDOR },
        },
        {
          path: 'licitacoes',
          name: 'licitacoes',
          component: () => import('@/views/Licitacoes.vue'),
          meta: { papeis: PAPEIS_LICITACOES },
        },
        {
          path: 'simulador',
          name: 'simulador',
          component: () => import('@/views/Simulador.vue'),
          meta: { papeis: PAPEIS_SIMULADOR },
        },
        {
          path: 'importacao',
          name: 'importacao',
          component: () => import('@/views/ImportacaoDados.vue'),
          meta: { papeis: PAPEIS_IMPORTACAO },
        },
        {
          path: 'acessos',
          name: 'acessos',
          component: () => import('@/views/GestaoAcessos.vue'),
          meta: { papeis: PAPEIS_ADMIN },
        },
        {
          path: 'sem-acesso',
          name: 'sem-acesso',
          component: () => import('@/views/PaginaSimples.vue'),
          meta: { titulo: 'Sem acesso', mensagem: 'Seu perfil não tem permissão para abrir esta tela.' },
        },
      ],
    },
    { path: '/:pathMatch(.*)*', redirect: { name: 'painel' } },
  ],
})

router.beforeEach((to) => {
  const auth = useAuthStore()

  if (to.meta.publica) {
    // quem ja tem sessao valida nao precisa ver o login de novo
    return to.name === 'login' && auth.sessaoValida() ? { name: 'painel' } : true
  }
  if (!auth.sessaoValida()) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
  if (to.meta.papeis && !auth.temAlgumPapel(...to.meta.papeis)) {
    return { name: 'sem-acesso' } // o backend tambem barra (403): isto so poupa uma tela quebrada
  }
  return true
})
