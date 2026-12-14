<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import NumeroAnimado from '@/components/ui/NumeroAnimado.vue'
import { useAuthStore } from '@/stores/authStore'
import { PAPEIS_ALMOX_OPERAR } from '@/router/papeis'
import {
  buscarItem,
  criarItemAlmox,
  listarAlertasAlmox,
  listarItens,
  listarMovimentos,
  movimentarItem,
} from '@/services/almoxarifadoService'
import { api } from '@/services/api'
import type { ItemAlmoxarifado, MovimentoAlmoxarifado, SecretariaItem } from '@/types/api'
import { formatarDataHora } from '@/utils/format'

/**
 * Almoxarifado: itens com saldo (soma das movimentacoes). Saida exige a secretaria requisitante e nunca deixa o
 * saldo negativo: o banco recusa e a mensagem volta aqui. Cada movimentacao fica registrada na trilha.
 */
const auth = useAuthStore()
const podeOperar = computed(() => auth.temAlgumPapel(...PAPEIS_ALMOX_OPERAR))

const itens = ref<ItemAlmoxarifado[]>([])
const alertas = ref<ItemAlmoxarifado[]>([])
const secretarias = ref<SecretariaItem[]>([])
const termo = ref('')
const selecionado = ref<ItemAlmoxarifado | null>(null)
const movimentos = ref<MovimentoAlmoxarifado[]>([])
const carregando = ref(false)
const erro = ref<string | null>(null)

const novo = ref(false)
const novoForm = ref({ codigo: '', descricao: '', unidade: '', categoria: '', estoqueMinimo: 0 })
const mov = ref({ tipo: 'ENTRADA' as 'ENTRADA' | 'SAIDA', quantidade: 1, secretariaId: '', documento: '', observacao: '' })
const enviando = ref(false)
const erroForm = ref<string | null>(null)
const ok = ref<string | null>(null)

const situacao = (i: ItemAlmoxarifado) => {
  if (i.saldo <= 0) return { rotulo: 'Em falta', classe: 'badge-critico' }
  if (i.abaixoDoMinimo) return { rotulo: 'Abaixo do mínimo', classe: 'badge-alerta' }
  return { rotulo: 'Regular', classe: 'badge-sucesso' }
}

const fmt = (n: number) => new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 3 }).format(n)
const erroDe = (e: unknown) => {
  const d = (e as { response?: { data?: { detail?: string } } })?.response?.data
  return d?.detail ?? 'Não foi possível concluir a operação.'
}

async function carregarLista() {
  carregando.value = true
  erro.value = null
  try {
    const [lista, al] = await Promise.all([listarItens(termo.value.trim() || undefined), listarAlertasAlmox()])
    itens.value = lista
    alertas.value = al
  } catch {
    erro.value = 'Não foi possível carregar o almoxarifado.'
  } finally {
    carregando.value = false
  }
}

async function abrir(item: ItemAlmoxarifado) {
  ok.value = null
  erroForm.value = null
  selecionado.value = await buscarItem(item.id)
  movimentos.value = await listarMovimentos(item.id)
}

async function atualizarSelecionado() {
  if (!selecionado.value) return
  selecionado.value = await buscarItem(selecionado.value.id)
  movimentos.value = await listarMovimentos(selecionado.value.id)
}

async function criarItem() {
  erroForm.value = null
  try {
    const r = await criarItemAlmox({
      codigo: novoForm.value.codigo,
      descricao: novoForm.value.descricao,
      unidade: novoForm.value.unidade,
      categoria: novoForm.value.categoria || undefined,
      estoqueMinimo: Number(novoForm.value.estoqueMinimo) || 0,
    })
    novo.value = false
    novoForm.value = { codigo: '', descricao: '', unidade: '', categoria: '', estoqueMinimo: 0 }
    await carregarLista()
    const criado = itens.value.find((i) => i.id === r.id)
    if (criado) await abrir(criado)
  } catch (e) {
    erroForm.value = erroDe(e)
  }
}

async function movimentar() {
  if (!selecionado.value) return
  erroForm.value = null
  ok.value = null
  if (mov.value.tipo === 'SAIDA' && !mov.value.secretariaId) {
    erroForm.value = 'Informe a secretaria que requisitou o material.'
    return
  }
  enviando.value = true
  try {
    const r = await movimentarItem(selecionado.value.id, {
      tipo: mov.value.tipo,
      quantidade: Number(mov.value.quantidade),
      secretariaId: mov.value.tipo === 'SAIDA' ? mov.value.secretariaId : undefined,
      documento: mov.value.documento || undefined,
      observacao: mov.value.observacao || undefined,
    })
    ok.value = `${mov.value.tipo === 'ENTRADA' ? 'Entrada' : 'Saída'} registrada. Saldo após: ${fmt(r.saldoApos)} ${selecionado.value.unidade}.`
    mov.value = { ...mov.value, quantidade: 1, documento: '', observacao: '' }
    await atualizarSelecionado()
    await carregarLista()
  } catch (e) {
    erroForm.value = erroDe(e)
  } finally {
    enviando.value = false
  }
}

watch(termo, () => {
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
        <p class="rotulo-secao">Compras e contratos · Materiais</p>
        <h1 class="titulo-secao">Almoxarifado</h1>
        <p class="mt-1 text-sm text-slate-500">Saldo de cada material pela soma das entradas e saídas. Saída acima do saldo é recusada.</p>
      </div>
      <button v-if="podeOperar" type="button" class="botao-primario" @click="novo = !novo">
        {{ novo ? 'Fechar' : 'Novo item' }}
      </button>
    </header>

    <section v-if="alertas.length" class="cartao entrada border-amber-300 dark:border-amber-700" aria-labelledby="t-alertas" style="--d: 0">
      <h2 id="t-alertas" class="rotulo-secao">Itens abaixo do estoque mínimo</h2>
      <p class="mt-2 text-3xl font-semibold tracking-tight tabular-nums"><NumeroAnimado :valor="alertas.length" /></p>
      <ul class="mt-3 flex flex-wrap gap-2">
        <li v-for="a in alertas" :key="a.id">
          <button type="button" class="hover-elevar rounded-full border border-slate-300 px-3 py-1 text-xs font-medium dark:border-slate-700" @click="abrir(a)">
            {{ a.descricao }} · {{ fmt(a.saldo) }} {{ a.unidade }}
          </button>
        </li>
      </ul>
    </section>

    <section v-if="novo" class="cartao entrada" aria-labelledby="t-novo" style="--d: 0">
      <h2 id="t-novo" class="titulo-secao">Cadastrar item</h2>
      <form class="mt-4 grid gap-4 sm:grid-cols-2 lg:grid-cols-5" @submit.prevent="criarItem">
        <label class="grid gap-1 text-sm font-medium">Código<input v-model="novoForm.codigo" class="campo" required maxlength="30" /></label>
        <label class="grid gap-1 text-sm font-medium lg:col-span-2">Descrição<input v-model="novoForm.descricao" class="campo" required maxlength="200" /></label>
        <label class="grid gap-1 text-sm font-medium">Unidade<input v-model="novoForm.unidade" class="campo" required maxlength="10" placeholder="RESMA, UN, CX" /></label>
        <label class="grid gap-1 text-sm font-medium">Estoque mínimo<input v-model.number="novoForm.estoqueMinimo" type="number" min="0" step="0.001" class="campo" /></label>
        <div class="sm:col-span-2 lg:col-span-5 flex items-center gap-3">
          <button type="submit" class="botao-primario">Cadastrar</button>
          <p v-if="erroForm" role="alert" class="text-sm text-red-600 dark:text-red-400">{{ erroForm }}</p>
        </div>
      </form>
    </section>

    <div class="grid grid-cols-[minmax(0,1fr)] gap-6 xl:grid-cols-[minmax(0,1fr)_minmax(0,24rem)]">
      <section class="cartao min-w-0 !p-0 entrada" aria-labelledby="t-lista" style="--d: 1">
        <div class="flex flex-wrap items-center justify-between gap-3 border-b border-slate-200 px-5 py-4 dark:border-slate-800">
          <h2 id="t-lista" class="titulo-secao">Itens</h2>
          <input v-model="termo" type="search" class="campo max-w-xs" placeholder="Buscar por código ou descrição" aria-label="Buscar item" />
        </div>
        <p v-if="erro" role="alert" class="px-5 py-4 text-sm text-red-600 dark:text-red-400">{{ erro }}</p>
        <div v-else class="overflow-x-auto">
          <table class="tabela-fiscal">
            <thead>
              <tr><th>Código</th><th>Descrição</th><th class="text-right">Saldo</th><th class="text-right">Mínimo</th><th>Situação</th></tr>
            </thead>
            <tbody>
              <tr
                v-for="(i, idx) in itens"
                :key="i.id"
                class="entrada hover-elevar cursor-pointer"
                :style="{ '--d': Math.min(idx, 12) }"
                :class="selecionado?.id === i.id ? 'bg-slate-100 dark:bg-slate-800/60' : ''"
                @click="abrir(i)"
              >
                <td class="id-mono">{{ i.codigo }}</td>
                <td>{{ i.descricao }} <span class="text-xs text-slate-500">· {{ i.unidade }}</span></td>
                <td class="text-right tabular-nums font-semibold"><NumeroAnimado :valor="i.saldo" :formato="fmt" /></td>
                <td class="text-right tabular-nums">{{ fmt(i.estoqueMinimo) }}</td>
                <td><span class="badge" :class="situacao(i).classe">{{ situacao(i).rotulo }}</span></td>
              </tr>
              <template v-if="carregando && !itens.length">
                <tr v-for="n in 4" :key="n" aria-hidden="true"><td colspan="5"><div class="h-4 w-full animate-pulse rounded-[2px] bg-slate-200 dark:bg-slate-700" /></td></tr>
              </template>
              <tr v-if="!itens.length && !carregando">
                <td colspan="5" class="py-10 text-center text-sm text-slate-500">Nenhum item cadastrado{{ termo ? ' para essa busca' : '' }}.</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <aside class="space-y-6 min-w-0">
        <section v-if="selecionado" class="cartao entrada" aria-labelledby="t-detalhe" style="--d: 2">
          <p class="rotulo-secao">{{ selecionado.codigo }}</p>
          <h2 id="t-detalhe" class="mt-1 text-lg font-semibold">{{ selecionado.descricao }}</h2>
          <p class="mt-4 text-4xl font-semibold tabular-nums">
            <NumeroAnimado :valor="selecionado.saldo" :formato="fmt" />
            <span class="text-base font-medium text-slate-500">{{ selecionado.unidade }}</span>
          </p>
          <p class="mt-1 text-sm text-slate-500">Mínimo: {{ fmt(selecionado.estoqueMinimo) }} {{ selecionado.unidade }}</p>

          <form v-if="podeOperar" class="mt-6 grid gap-4 border-t border-slate-200 pt-5 dark:border-slate-800" @submit.prevent="movimentar">
            <div class="grid grid-cols-2 gap-2" role="radiogroup" aria-label="Tipo de movimentação">
              <button type="button" class="botao-vidro" :aria-pressed="mov.tipo === 'ENTRADA'" :class="mov.tipo === 'ENTRADA' ? 'ring-2 ring-slate-900 dark:ring-slate-100' : ''" @click="mov.tipo = 'ENTRADA'">Entrada</button>
              <button type="button" class="botao-vidro" :aria-pressed="mov.tipo === 'SAIDA'" :class="mov.tipo === 'SAIDA' ? 'ring-2 ring-slate-900 dark:ring-slate-100' : ''" @click="mov.tipo = 'SAIDA'">Saída</button>
            </div>
            <label class="grid gap-1 text-sm font-medium">Quantidade<input v-model.number="mov.quantidade" type="number" min="0.001" step="0.001" class="campo" required /></label>
            <label v-if="mov.tipo === 'SAIDA'" class="grid gap-1 text-sm font-medium">Secretaria requisitante
              <select v-model="mov.secretariaId" class="campo" required>
                <option value="" disabled>Selecione</option>
                <option v-for="s in secretarias" :key="s.id" :value="s.id">{{ s.nome }}</option>
              </select>
            </label>
            <label class="grid gap-1 text-sm font-medium">Documento (opcional)<input v-model="mov.documento" class="campo" maxlength="60" placeholder="Nota fiscal, requisição" /></label>
            <button type="submit" class="botao-primario" :disabled="enviando">{{ enviando ? 'Registrando…' : 'Registrar' }}</button>
            <p v-if="erroForm" role="alert" class="text-sm text-red-600 dark:text-red-400">{{ erroForm }}</p>
            <p v-if="ok" role="status" class="text-sm text-emerald-700 dark:text-emerald-400">{{ ok }}</p>
          </form>

          <h3 class="rotulo-secao mt-6">Movimentações</h3>
          <ol class="mt-3 max-h-80 space-y-3 overflow-y-auto text-sm">
            <li v-for="(m, idx) in movimentos" :key="m.id" class="entrada border-l-2 pl-3" :style="{ '--d': Math.min(idx, 10) }"
                :class="m.tipo === 'ENTRADA' ? 'border-emerald-500' : 'border-rose-500'">
              <p class="font-medium">
                {{ m.tipo === 'ENTRADA' ? 'Entrada' : 'Saída' }} de {{ fmt(m.quantidade) }} {{ selecionado.unidade }}
                <span class="text-slate-500">· saldo {{ fmt(m.saldoApos) }}</span>
              </p>
              <p class="text-xs text-slate-500">
                {{ formatarDataHora(m.criadoEm) }} · {{ m.ator }}<span v-if="m.secretaria"> · {{ m.secretaria }}</span>
              </p>
              <p v-if="m.documento || m.observacao" class="text-xs text-slate-600 dark:text-slate-400">{{ m.documento }}{{ m.documento && m.observacao ? ' — ' : '' }}{{ m.observacao }}</p>
            </li>
            <li v-if="!movimentos.length" class="text-slate-500">Nenhuma movimentação ainda.</li>
          </ol>
        </section>
        <section v-else class="cartao text-sm text-slate-500">Escolha um item para ver o saldo e registrar entradas e saídas.</section>
      </aside>
    </div>
  </main>
</template>
