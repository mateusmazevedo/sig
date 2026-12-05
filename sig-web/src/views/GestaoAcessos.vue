<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import ConfirmarDialog from '@/components/acessos/ConfirmarDialog.vue'
import NovoUsuarioDrawer from '@/components/acessos/NovoUsuarioDrawer.vue'
import SenhaTemporariaDialog from '@/components/acessos/SenhaTemporariaDialog.vue'
import TrocarSenhaDialog from '@/components/acessos/TrocarSenhaDialog.vue'
import UsuariosTabela from '@/components/acessos/UsuariosTabela.vue'
import EstadoVazio from '@/components/ui/EstadoVazio.vue'
import Paginacao from '@/components/ui/Paginacao.vue'
import { useUsuarios, type FiltroStatus } from '@/composables/useUsuarios'
import { buscarSecretarias } from '@/services/importacaoService'
import { listarPerfis } from '@/services/usuariosService'
import { useAuthStore } from '@/stores/authStore'
import { useNotificationStore } from '@/stores/notificationStore'
import type { PerfilOpcao, SecretariaItem, UsuarioCriado, UsuarioItem } from '@/types/api'

const auth = useAuthStore()
const notificacoes = useNotificationStore()
const u = useUsuarios()

const perfis = ref<PerfilOpcao[]>([])
const secretarias = ref<SecretariaItem[]>([])
const drawerAberto = ref(false)
/** Usuario cujo acesso esta sendo editado; null = o painel esta no modo "novo usuario". */
const emEdicao = ref<UsuarioItem | null>(null)
const trocarSenhaAberto = ref(false)
const alvoRedefinicao = ref<UsuarioItem | null>(null)
const redefinindo = ref(false)
const senhaMostrada = ref<{ nome: string; email: string; senha: string; contexto: 'criado' | 'redefinida' } | null>(null)

const primeiraCarga = computed(() => u.carregando.value && u.itens.value.length === 0 && !u.erro.value)
const vazio = computed(() => !u.carregando.value && !u.erro.value && u.itens.value.length === 0)

const FILTROS: { valor: FiltroStatus; rotulo: string }[] = [
  { valor: 'todos', rotulo: 'Todos' },
  { valor: 'ativos', rotulo: 'Ativos' },
  { valor: 'inativos', rotulo: 'Inativos' },
]

onMounted(async () => {
  void u.carregar()
  try {
    perfis.value = await listarPerfis()
  } catch {
    /* o interceptor ja avisou; o formulario fica sem chips ate recarregar */
  }
  try {
    secretarias.value = (await buscarSecretarias()).filter((x) => x.ativo)
  } catch {
    secretarias.value = []
  }
})

function limparFiltros() {
  u.busca.value = ''
  u.definirFiltro('todos')
}

function abrirNovo() {
  emEdicao.value = null
  drawerAberto.value = true
}

function abrirEdicao(usuario: UsuarioItem) {
  emEdicao.value = usuario
  drawerAberto.value = true
}

function aoSalvarPerfis(atualizado: UsuarioItem) {
  drawerAberto.value = false
  u.substituir(atualizado)
  notificacoes.sucesso(
    `Os perfis de ${atualizado.nome} foram atualizados. Valem a partir do próximo login da pessoa.`,
    'Acessos atualizados',
  )
}

function aoCriar(resposta: UsuarioCriado) {
  drawerAberto.value = false
  notificacoes.sucesso(`${resposta.usuario.nome} já pode acessar o sistema.`, 'Usuário criado')
  senhaMostrada.value = {
    nome: resposta.usuario.nome,
    email: resposta.usuario.email,
    senha: resposta.senhaTemporaria,
    contexto: 'criado',
  }
  void u.carregar()
}

async function confirmarRedefinicao() {
  const alvo = alvoRedefinicao.value
  if (!alvo) return
  redefinindo.value = true
  const senha = await u.redefinir(alvo)
  redefinindo.value = false
  alvoRedefinicao.value = null
  if (senha) {
    senhaMostrada.value = { nome: alvo.nome, email: alvo.email, senha, contexto: 'redefinida' }
  }
}

async function aoTrocarSenha() {
  trocarSenhaAberto.value = false
  notificacoes.sucesso('Entre novamente com a nova senha.', 'Senha alterada')
  await auth.sair()
}
</script>

<template>
  <div class="relative min-h-dvh overflow-x-clip">
    <!-- brilho decorativo nas cores do municipio -->
    <div class="pointer-events-none absolute -top-40 left-1/2 h-96 w-[48rem] -translate-x-1/2 rounded-full bg-primary/10 blur-3xl" aria-hidden="true" />

    <main class="relative mx-auto max-w-6xl px-4 pb-[calc(env(safe-area-inset-bottom)+3rem)] pt-10 sm:px-6 sm:pt-14">
      <!-- senha provisoria: lembrete -->
      <div
        v-if="auth.deveTrocarSenha"
        class="mb-6 flex flex-col gap-3 rounded-2xl bg-amber-50/80 dark:bg-amber-500/10 p-4 ring-1 ring-inset ring-amber-200 dark:ring-amber-500/30  sm:flex-row sm:items-center sm:justify-between"
        role="status"
      >
        <p class="text-sm text-amber-900 dark:text-amber-200">
          <strong class="font-semibold">Sua senha ainda é provisória.</strong> Troque-a agora para proteger a conta do município.
        </p>
        <button
          type="button"
          class="min-h-11 shrink-0 rounded-xl bg-amber-900 px-4 text-sm font-semibold text-white transition hover:bg-amber-950 dark:bg-amber-400 dark:text-amber-950 dark:hover:bg-amber-300"
          @click="trocarSenhaAberto = true"
        >
          Alterar senha
        </button>
      </div>

      <div class="flex flex-col gap-6 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <p class="rotulo-secao !text-primary">Administração</p>
          <h1 class="mt-3 titulo-pagina">Gestão de acessos</h1>
          <p class="mt-3 max-w-xl text-base leading-relaxed text-slate-600 dark:text-slate-400">
            Quem pode entrar no SIG, em qual cargo e de qual secretaria. Convide pessoas, ajuste permissões e suspenda acessos em segundos.
          </p>
        </div>
        <button
          type="button"
          class="botao-primario shrink-0"
          @click="abrirNovo"
        >
          <svg class="h-5 w-5" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" aria-hidden="true">
            <path d="M12 5v14M5 12h14" />
          </svg>
          Novo usuário
        </button>
      </div>

      <!-- cartao principal -->
      <section
        class="vidro mt-10 overflow-hidden rounded-2xl"
        aria-label="Lista de usuários"
      >
        <!-- ferramentas -->
        <div class="flex flex-col gap-4 border-b border-slate-900/[0.06] p-5 dark:border-white/10 sm:flex-row sm:items-center sm:justify-between sm:p-6">
          <label class="relative block sm:w-80">
            <span class="sr-only">Buscar por nome ou e-mail</span>
            <svg class="pointer-events-none absolute left-3.5 top-1/2 h-5 w-5 -translate-y-1/2 text-slate-500 dark:text-slate-400" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true">
              <circle cx="11" cy="11" r="7" />
              <path d="m20 20-3.5-3.5" />
            </svg>
            <input
              v-model="u.busca.value"
              type="search"
              placeholder="Buscar por nome ou e-mail"
              class="block min-h-11 w-full rounded-xl border-0 bg-slate-100 dark:bg-slate-800/80 py-2 pl-11 pr-3 text-sm text-slate-900 dark:text-slate-100 placeholder:text-slate-500 dark:placeholder:text-slate-400 focus:bg-white dark:focus:bg-slate-800 focus:ring-2 focus:ring-primary"
            />
          </label>

          <div class="flex items-center justify-between gap-3 sm:justify-end">
            <div class="inline-flex rounded-xl bg-slate-100 dark:bg-slate-800 p-1" role="group" aria-label="Filtrar por situação">
              <button
                v-for="f in FILTROS"
                :key="f.valor"
                type="button"
                class="min-h-9 rounded-lg px-3.5 text-sm font-medium transition"
                :class="u.filtro.value === f.valor ? 'bg-white dark:bg-slate-700 text-slate-900 dark:text-slate-100 shadow-sm' : 'text-slate-600 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-100'"
                :aria-pressed="u.filtro.value === f.valor"
                @click="u.definirFiltro(f.valor)"
              >
                {{ f.rotulo }}
              </button>
            </div>
          </div>
        </div>

        <!-- conteudo -->
        <EstadoVazio
          v-if="u.erro.value"
          variante="erro"
          titulo="Não foi possível carregar os usuários"
          descricao="Verifique sua conexão e tente novamente."
        >
          <template #acao>
            <button type="button" class="min-h-11 rounded-xl bg-slate-900 px-5 text-sm font-semibold text-white transition hover:bg-slate-800 dark:bg-slate-100 dark:text-slate-900 dark:hover:bg-white" @click="u.carregar()">
              Tentar novamente
            </button>
          </template>
        </EstadoVazio>

        <EstadoVazio
          v-else-if="vazio && u.filtrando.value"
          variante="sem-resultados"
          titulo="Nenhum usuário encontrado"
          descricao="Nada corresponde à busca ou ao filtro escolhidos. Tente outros termos."
        >
          <template #acao>
            <button type="button" class="min-h-11 rounded-xl px-5 text-sm font-semibold text-primary transition hover:bg-primary/10" @click="limparFiltros">
              Limpar busca e filtros
            </button>
          </template>
        </EstadoVazio>

        <EstadoVazio
          v-else-if="vazio"
          variante="vazio"
          titulo="Ainda não há usuários aqui"
          descricao="Convide a primeira pessoa do município. Ela receberá uma senha provisória para entrar."
        >
          <template #acao>
            <button type="button" class="min-h-12 rounded-xl bg-gradient-to-b from-primary to-primary-dark px-5 text-sm font-semibold text-primary-contrast shadow-md shadow-primary/25 transition hover:brightness-110" @click="abrirNovo">
              Criar o primeiro usuário
            </button>
          </template>
        </EstadoVazio>

        <UsuariosTabela
          v-else
          :usuarios="u.itens.value"
          :secretarias="secretarias"
          :esqueleto="primeiraCarga"
          :atualizando="u.carregando.value && !primeiraCarga"
          :processando="u.processando.value"
          :meu-id="auth.id"
          :sou-master="auth.temAlgumPapel('MASTER')"
          @alternar="u.alternarStatus"
          @editar="abrirEdicao"
          @redefinir="alvoRedefinicao = $event"
        />

        <div v-if="!u.erro.value && !vazio" class="border-t border-slate-900/[0.06] bg-slate-50 px-5 py-4 dark:border-white/10 dark:bg-white/[0.03] sm:px-6">
          <Paginacao
            :pagina="u.pagina.value"
            :total-paginas="u.totalPaginas.value"
            :total="u.total.value"
            :tamanho="u.tamanho"
            :desabilitado="u.carregando.value"
            @mudar="u.irParaPagina"
          />
        </div>
      </section>
    </main>

    <!-- camadas -->
    <NovoUsuarioDrawer
      :aberto="drawerAberto"
      :perfis="perfis"
      :secretarias="secretarias"
      :usuario="emEdicao"
      :meu-id="auth.id"
      @fechar="drawerAberto = false"
      @criado="aoCriar"
      @salvo="aoSalvarPerfis"
    />

    <ConfirmarDialog
      :aberto="!!alvoRedefinicao"
      titulo="Redefinir a senha?"
      :descricao="`Será gerada uma nova senha provisória para ${alvoRedefinicao?.nome ?? ''}. A senha atual deixa de funcionar imediatamente, e um eventual bloqueio por tentativas é liberado.`"
      rotulo-confirmar="Redefinir senha"
      :carregando="redefinindo"
      @confirmar="confirmarRedefinicao"
      @cancelar="alvoRedefinicao = null"
    />

    <SenhaTemporariaDialog
      :aberto="!!senhaMostrada"
      :nome="senhaMostrada?.nome ?? ''"
      :email="senhaMostrada?.email ?? ''"
      :senha="senhaMostrada?.senha ?? ''"
      :contexto="senhaMostrada?.contexto ?? 'criado'"
      @concluir="senhaMostrada = null"
    />

    <TrocarSenhaDialog
      :aberto="trocarSenhaAberto"
      :obrigatoria="false"
      @fechar="trocarSenhaAberto = false"
      @alterada="aoTrocarSenha"
    />
  </div>
</template>
