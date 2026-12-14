<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import NumeroAnimado from '@/components/ui/NumeroAnimado.vue'
import { useAuthStore } from '@/stores/authStore'
import { PAPEIS_PATRIMONIO_OPERAR } from '@/router/papeis'
import { api } from '@/services/api'
import { buscarBem, cadastrarBem, listarBens, listarMovimentosBem, movimentarBem } from '@/services/patrimonioService'
import type { BemPatrimonial, MovimentoPatrimonial, SecretariaItem } from '@/types/api'
import { formatarDataHora, formatarMoeda } from '@/utils/format'

/**
 * Patrimonio: bens tombados. Localizacao e situacao mudam so por movimentacao (transferencia ou baixa); a origem
 * e sempre a secretaria responsavel hoje. Bem baixado nao recebe mais movimentacao. Tudo vai para a trilha.
 */
const auth = useAuthStore()
const podeOperar = computed(() => auth.temAlgumPapel(...PAPEIS_PATRIMONIO_OPERAR))

const bens = ref<BemPatrimonial[]>([])
const secretarias = ref<SecretariaItem[]>([])
const termo = ref('')
const filtroSituacao = ref('')
const filtroSecretaria = ref('')
const selecionado = ref<BemPatrimonial | null>(null)
const movimentos = ref<MovimentoPatrimonial[]>([])
const erro = ref<string | null>(null)
const carregando = ref(false)

const novo = ref(false)
const novoForm = ref({ tombamento: '', descricao: '', categoria: '', valorAquisicao: 0, dataAquisicao: '', secretariaId: '', localFisico: '' })
const mov = ref({ tipo: 'TRANSFERENCIA' as 'TRANSFERENCIA' | 'BAIXA', paraSecretariaId: '', motivo: '' })
const enviando = ref(false)
const erroForm = ref<string | null>(null)
const ok = ref<string | null>(null)

const emUso = computed(() => bens.value.filter((b) => b.situacao === 'EM_USO'))
const valorEmUso = computed(() => emUso.value.reduce((soma, b) => soma + b.valorAquisicao, 0))
const destinos = computed(() => secretarias.value.filter((s) => s.id !== selecionado.value?.secretariaId))

const erroDe = (e: unknown) => {
  const d = (e as { response?: { data?: { detail?: string } } })?.response?.data
  return d?.detail ?? 'Não foi possível concluir a operação.'
}

async function carregarLista() {
  carregando.value = true
  erro.value = null
  try {
    bens.value = await listarBens({
      q: termo.value.trim() || undefined,
      situacao: filtroSituacao.value || undefined,
      secretariaId: filtroSecretaria.value || undefined,
    })
  } catch {
    erro.value = 'Não foi possível carregar o patrimônio.'
  } finally {
    carregando.value = false
  }
}

async function abrir(b: BemPatrimonial) {
  ok.value = null
  erroForm.value = null
  mov.value = { tipo: 'TRANSFERENCIA', paraSecretariaId: '', motivo: '' }
  selecionado.value = await buscarBem(b.id)
  movimentos.value = await listarMovimentosBem(b.id)
}

async function criar() {
  erroForm.value = null
  try {
    const r = await cadastrarBem({
      tombamento: novoForm.value.tombamento,
      descricao: novoForm.value.descricao,
      categoria: novoForm.value.categoria || undefined,
      valorAquisicao: Number(novoForm.value.valorAquisicao),
      dataAquisicao: novoForm.value.dataAquisicao,
      secretariaId: novoForm.value.secretariaId,
      localFisico: novoForm.value.localFisico || undefined,
    })
    novo.value = false
    novoForm.value = { tombamento: '', descricao: '', categoria: '', valorAquisicao: 0, dataAquisicao: '', secretariaId: '', localFisico: '' }
    await carregarLista()
    const criado = bens.value.find((b) => b.id === r.id)
    if (criado) await abrir(criado)
  } catch (e) {
    erroForm.value = erroDe(e)
  }
}

async function movimentar() {
  if (!selecionado.value) return
  erroForm.value = null
  ok.value = null
  if (mov.value.tipo === 'TRANSFERENCIA' && !mov.value.paraSecretariaId) {
    erroForm.value = 'Escolha a secretaria de destino.'
    return
  }
  enviando.value = true
  try {
    await movimentarBem(selecionado.value.id, {
      tipo: mov.value.tipo,
      paraSecretariaId: mov.value.tipo === 'TRANSFERENCIA' ? mov.value.paraSecretariaId : undefined,
      motivo: mov.value.motivo,
    })
    ok.value = mov.value.tipo === 'BAIXA' ? 'Bem baixado.' : 'Transferência registrada.'
    await abrir({ id: selecionado.value.id } as BemPatrimonial)
    await carregarLista()
  } catch (e) {
    erroForm.value = erroDe(e)
  } finally {
    enviando.value = false
  }
}

watch([termo, filtroSituacao, filtroSecretaria], () => {
  void carregarLista()
})

onMounted(async () => {
  await carregarLista()
  try {
    secretarias.value = await api.get<SecretariaItem[]>('/api/v1/secretarias', { silent: true }).then((r) => r.data)
  } catch {
    secretarias.value = []
  }
})
</script>

<template>
  <main class="relative w-full space-y-8 px-4 pb-12 pt-4 sm:px-6">
    <header class="flex flex-wrap items-end justify-between gap-x-8 gap-y-5 border-b border-slate-200 pb-6 dark:border-slate-800">
      <div>
        <p class="rotulo-secao">Administração · Bens</p>
        <h1 class="titulo-secao">Patrimônio</h1>
        <p class="mt-1 text-sm text-slate-500">Bens tombados e seu responsável. Transferência e baixa ficam registradas na trilha.</p>
      </div>
      <button v-if="podeOperar" type="button" class="botao-primario" @click="novo = !novo">{{ novo ? 'Fechar' : 'Tombar bem' }}</button>
    </header>

    <section class="grid gap-4 sm:grid-cols-2" aria-label="Números do patrimônio">
      <div class="cartao entrada" style="--d: 0">
        <p class="rotulo-secao">Bens em uso</p>
        <p class="mt-2 text-3xl font-semibold tabular-nums"><NumeroAnimado :valor="emUso.length" /></p>
      </div>
      <div class="cartao entrada" style="--d: 1">
        <p class="rotulo-secao">Valor de aquisição em uso</p>
        <p class="mt-2 text-3xl font-semibold tabular-nums"><NumeroAnimado :valor="valorEmUso" :formato="(n) => formatarMoeda(n)" /></p>
      </div>
    </section>

    <section v-if="novo" class="cartao entrada" aria-labelledby="t-novo" style="--d: 0">
      <h2 id="t-novo" class="titulo-secao">Tombar bem</h2>
      <form class="mt-4 grid gap-4 sm:grid-cols-2 lg:grid-cols-3" @submit.prevent="criar">
        <label class="grid gap-1 text-sm font-medium">Tombamento<input v-model="novoForm.tombamento" class="campo" required maxlength="30" /></label>
        <label class="grid gap-1 text-sm font-medium lg:col-span-2">Descrição<input v-model="novoForm.descricao" class="campo" required maxlength="200" /></label>
        <label class="grid gap-1 text-sm font-medium">Categoria<input v-model="novoForm.categoria" class="campo" maxlength="60" /></label>
        <label class="grid gap-1 text-sm font-medium">Valor de aquisição (R$)<input v-model.number="novoForm.valorAquisicao" type="number" min="0" step="0.01" class="campo" required /></label>
        <label class="grid gap-1 text-sm font-medium">Data de aquisição<input v-model="novoForm.dataAquisicao" type="date" class="campo" required /></label>
        <label class="grid gap-1 text-sm font-medium">Secretaria responsável
          <select v-model="novoForm.secretariaId" class="campo" required>
            <option value="" disabled>Selecione</option>
            <option v-for="s in secretarias" :key="s.id" :value="s.id">{{ s.nome }}</option>
          </select>
        </label>
        <label class="grid gap-1 text-sm font-medium lg:col-span-2">Local físico<input v-model="novoForm.localFisico" class="campo" maxlength="150" /></label>
        <div class="sm:col-span-2 lg:col-span-3 flex items-center gap-3">
          <button type="submit" class="botao-primario">Tombar</button>
          <p v-if="erroForm" role="alert" class="text-sm text-red-600 dark:text-red-400">{{ erroForm }}</p>
        </div>
      </form>
    </section>

    <div class="grid grid-cols-[minmax(0,1fr)] gap-6 xl:grid-cols-[minmax(0,1fr)_minmax(0,24rem)]">
      <section class="cartao min-w-0 !p-0 entrada" aria-labelledby="t-lista" style="--d: 1">
        <div class="flex flex-wrap items-center gap-3 border-b border-slate-200 px-5 py-4 dark:border-slate-800">
          <h2 id="t-lista" class="titulo-secao mr-auto">Bens</h2>
          <input v-model="termo" type="search" class="campo w-full sm:w-56" placeholder="Tombamento ou descrição" aria-label="Buscar bem" />
          <select v-model="filtroSituacao" class="campo w-full sm:w-40" aria-label="Situação">
            <option value="">Todas as situações</option>
            <option value="EM_USO">Em uso</option>
            <option value="BAIXADO">Baixado</option>
          </select>
          <select v-model="filtroSecretaria" class="campo w-full sm:w-56" aria-label="Secretaria responsável">
            <option value="">Todas as secretarias</option>
            <option v-for="s in secretarias" :key="s.id" :value="s.id">{{ s.nome }}</option>
          </select>
        </div>
        <p v-if="erro" role="alert" class="px-5 py-4 text-sm text-red-600 dark:text-red-400">{{ erro }}</p>
        <div v-else class="overflow-x-auto">
          <table class="tabela-fiscal">
            <thead><tr><th>Tombamento</th><th>Descrição</th><th>Responsável</th><th class="text-right">Valor</th><th>Situação</th></tr></thead>
            <tbody>
              <tr v-for="(b, idx) in bens" :key="b.id" class="entrada hover-elevar cursor-pointer" :style="{ '--d': Math.min(idx, 12) }"
                  :class="selecionado?.id === b.id ? 'bg-slate-100 dark:bg-slate-800/60' : ''" @click="abrir(b)">
                <td class="id-mono">{{ b.tombamento }}</td>
                <td>{{ b.descricao }}</td>
                <td>{{ b.secretaria }}</td>
                <td class="text-right tabular-nums">{{ formatarMoeda(b.valorAquisicao) }}</td>
                <td><span class="badge" :class="b.situacao === 'EM_USO' ? 'badge-sucesso' : 'badge-neutro'">{{ b.situacao === 'EM_USO' ? 'Em uso' : 'Baixado' }}</span></td>
              </tr>
              <tr v-if="!bens.length && !carregando">
                <td colspan="5" class="py-10 text-center text-sm text-slate-500">Nenhum bem encontrado.</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <aside class="min-w-0 space-y-6">
        <section v-if="selecionado" class="cartao entrada" aria-labelledby="t-bem" style="--d: 2">
          <p class="rotulo-secao">{{ selecionado.tombamento }}</p>
          <h2 id="t-bem" class="mt-1 text-lg font-semibold">{{ selecionado.descricao }}</h2>
          <dl class="mt-4 grid grid-cols-2 gap-3 text-sm">
            <div><dt class="text-slate-500">Responsável</dt><dd class="font-medium">{{ selecionado.secretaria }}</dd></div>
            <div><dt class="text-slate-500">Local</dt><dd class="font-medium">{{ selecionado.localFisico ?? '—' }}</dd></div>
            <div><dt class="text-slate-500">Valor</dt><dd class="font-medium tabular-nums">{{ formatarMoeda(selecionado.valorAquisicao) }}</dd></div>
            <div><dt class="text-slate-500">Situação</dt><dd><span class="badge" :class="selecionado.situacao === 'EM_USO' ? 'badge-sucesso' : 'badge-neutro'">{{ selecionado.situacao === 'EM_USO' ? 'Em uso' : 'Baixado' }}</span></dd></div>
          </dl>

          <form v-if="podeOperar && selecionado.situacao === 'EM_USO'" class="mt-6 grid gap-4 border-t border-slate-200 pt-5 dark:border-slate-800" @submit.prevent="movimentar">
            <div class="grid grid-cols-2 gap-2" role="radiogroup" aria-label="Tipo de movimentação">
              <button type="button" class="botao-vidro" :aria-pressed="mov.tipo === 'TRANSFERENCIA'" :class="mov.tipo === 'TRANSFERENCIA' ? 'ring-2 ring-slate-900 dark:ring-slate-100' : ''" @click="mov.tipo = 'TRANSFERENCIA'">Transferir</button>
              <button type="button" class="botao-vidro" :aria-pressed="mov.tipo === 'BAIXA'" :class="mov.tipo === 'BAIXA' ? 'ring-2 ring-slate-900 dark:ring-slate-100' : ''" @click="mov.tipo = 'BAIXA'">Dar baixa</button>
            </div>
            <label v-if="mov.tipo === 'TRANSFERENCIA'" class="grid gap-1 text-sm font-medium">Nova secretaria
              <select v-model="mov.paraSecretariaId" class="campo" required>
                <option value="" disabled>Selecione</option>
                <option v-for="s in destinos" :key="s.id" :value="s.id">{{ s.nome }}</option>
              </select>
            </label>
            <label class="grid gap-1 text-sm font-medium">Motivo<input v-model="mov.motivo" class="campo" required minlength="5" maxlength="300" /></label>
            <button type="submit" class="botao-primario" :disabled="enviando">{{ enviando ? 'Registrando…' : mov.tipo === 'BAIXA' ? 'Confirmar baixa' : 'Confirmar transferência' }}</button>
            <p v-if="erroForm" role="alert" class="text-sm text-red-600 dark:text-red-400">{{ erroForm }}</p>
          </form>
          <p v-if="ok" role="status" class="mt-4 text-sm text-emerald-700 dark:text-emerald-400">{{ ok }}</p>

          <h3 class="rotulo-secao mt-6">Histórico</h3>
          <ol class="mt-3 max-h-80 space-y-3 overflow-y-auto text-sm">
            <li v-for="(m, idx) in movimentos" :key="m.id" class="entrada border-l-2 border-slate-400 pl-3" :style="{ '--d': Math.min(idx, 10) }">
              <p class="font-medium">
                {{ m.tipo === 'BAIXA' ? 'Baixa' : `Transferência para ${m.paraSecretaria}` }}
              </p>
              <p class="text-xs text-slate-500">{{ formatarDataHora(m.criadoEm) }} · {{ m.ator }} · de {{ m.deSecretaria }}</p>
              <p class="text-xs text-slate-600 dark:text-slate-400">{{ m.motivo }}</p>
            </li>
            <li v-if="!movimentos.length" class="text-slate-500">Sem movimentações.</li>
          </ol>
        </section>
        <section v-else class="cartao text-sm text-slate-500">Escolha um bem para ver o histórico e transferir ou dar baixa.</section>
      </aside>
    </div>
  </main>
</template>
