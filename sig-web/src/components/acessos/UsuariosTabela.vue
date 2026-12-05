<script setup lang="ts">
import { computed } from 'vue'
import MenuAcoes, { type ItemMenu } from '@/components/ui/MenuAcoes.vue'
import PerfilChip from '@/components/ui/PerfilChip.vue'
import ToggleSwitch from '@/components/ui/ToggleSwitch.vue'
import type { SecretariaItem, UsuarioItem } from '@/types/api'
import { agruparPorSecretaria } from '@/utils/acessos'
import { gradienteDoAvatar, iniciais, tempoRelativo } from '@/utils/pessoa'

const props = defineProps<{
  usuarios: UsuarioItem[]
  /** Secretarias do municipio (nomes dos grupos). */
  secretarias: SecretariaItem[]
  /** Primeira carga (sem linhas ainda): mostra o esqueleto. */
  esqueleto?: boolean
  /** Recarregando com linhas na tela: escurece de leve e mostra a barra de progresso. */
  atualizando?: boolean
  processando: Set<string>
  /** Id do usuario logado (ele nao pode se inativar nem redefinir a propria senha). */
  meuId: string | null
  /** So um MASTER mexe em conta MASTER; para os demais essas linhas ficam protegidas. */
  souMaster: boolean
}>()

const emit = defineEmits<{
  alternar: [usuario: UsuarioItem, ativo: boolean]
  editar: [usuario: UsuarioItem]
  redefinir: [usuario: UsuarioItem]
}>()

const grupos = computed(() => agruparPorSecretaria(props.usuarios, props.secretarias))

const agora = computed(() => Date.now())
const bloqueado = (u: UsuarioItem) => !!u.bloqueadoAte && new Date(u.bloqueadoAte).getTime() > agora.value
const souEu = (u: UsuarioItem) => u.id === props.meuId
/** Conta MASTER vista por quem nao e MASTER: a API recusaria qualquer acao, entao nem oferecemos. */
const protegido = (u: UsuarioItem) => u.perfis.includes('MASTER') && !props.souMaster
const MOTIVO_PROTEGIDO = 'Somente um administrador master altera esta conta'

function itensDe(u: UsuarioItem): ItemMenu[] {
  return [
    { id: 'editar', rotulo: 'Editar acessos', icone: 'editar', desabilitado: protegido(u), dica: MOTIVO_PROTEGIDO },
    {
      id: 'redefinir',
      rotulo: 'Redefinir senha',
      icone: 'chave',
      desabilitado: souEu(u) || protegido(u),
      dica: souEu(u) ? 'Para a sua conta, use “Alterar minha senha”' : MOTIVO_PROTEGIDO,
    },
  ]
}

function escolher(u: UsuarioItem, id: string) {
  if (id === 'editar') emit('editar', u)
  else if (id === 'redefinir') emit('redefinir', u)
}
</script>

<template>
  <div class="relative">
    <!-- barra de progresso enquanto atualiza -->
    <div v-if="atualizando" class="absolute inset-x-0 top-0 z-10 h-0.5 overflow-hidden bg-primary/10" role="progressbar" aria-label="Atualizando">
      <div class="barra h-full w-1/3 rounded-full bg-primary" />
    </div>

    <!-- ===================== desktop: tabela ===================== -->
    <div class="hidden overflow-x-auto md:block">
    <table class="w-full text-left" :class="{ 'opacity-60 transition-opacity': atualizando }">
      <caption class="sr-only">Usuários do município</caption>
      <thead class="border-b border-slate-900/[0.06] bg-slate-50 dark:border-white/10 dark:bg-white/[0.03] text-xs font-semibold uppercase tracking-wider text-slate-500 dark:text-slate-400">
        <tr>
          <th scope="col" class="px-6 py-4">Usuário</th>
          <th scope="col" class="px-6 py-4">Cargo</th>
          <th scope="col" class="px-6 py-4">Último acesso</th>
          <th scope="col" class="px-6 py-4">Acesso</th>
          <th scope="col" class="px-6 py-4 text-right"><span class="sr-only">Ações</span></th>
        </tr>
      </thead>

      <tbody v-if="esqueleto" class="divide-y divide-slate-100 dark:divide-slate-800" aria-busy="true">
        <tr v-for="n in 6" :key="n">
          <td class="px-6 py-5">
            <div class="flex items-center gap-3">
              <div class="h-10 w-10 animate-pulse rounded-full bg-slate-200 dark:bg-slate-700" />
              <div class="space-y-2">
                <div class="h-3.5 w-36 animate-pulse rounded bg-slate-200 dark:bg-slate-700" />
                <div class="h-3 w-48 animate-pulse rounded bg-slate-100 dark:bg-slate-800" />
              </div>
            </div>
          </td>
          <td class="px-6 py-5"><div class="h-6 w-28 animate-pulse rounded-full bg-slate-100 dark:bg-slate-800" /></td>
          <td class="px-6 py-5"><div class="h-3.5 w-20 animate-pulse rounded bg-slate-100 dark:bg-slate-800" /></td>
          <td class="px-6 py-5"><div class="h-7 w-24 animate-pulse rounded-full bg-slate-100 dark:bg-slate-800" /></td>
          <td class="px-6 py-5"><div class="ml-auto h-9 w-9 animate-pulse rounded-xl bg-slate-100 dark:bg-slate-800" /></td>
        </tr>
      </tbody>

      <tbody v-for="g in grupos" v-else :key="g.chave" class="divide-y divide-slate-100 border-b border-slate-200 dark:divide-slate-800 dark:border-slate-700">
        <tr class="bg-slate-100/80 dark:bg-slate-800/60">
          <th scope="colgroup" colspan="5" class="px-6 py-2.5 text-left text-xs font-semibold uppercase tracking-wider text-slate-700 dark:text-slate-300">
            {{ g.nome }}
            <span class="ml-2 rounded-full bg-white px-2 py-0.5 text-[11px] font-medium normal-case tracking-normal text-slate-600 ring-1 ring-inset ring-slate-300 dark:bg-slate-900 dark:text-slate-400 dark:ring-slate-600">
              {{ g.usuarios.length }} {{ g.usuarios.length === 1 ? 'usuário' : 'usuários' }}
            </span>
          </th>
        </tr>
        <tr v-for="u in g.usuarios" :key="u.id" class="group transition-colors duration-150 hover:bg-white dark:hover:bg-white/[0.04]">
          <td class="px-6 py-4">
            <div class="flex items-center gap-3">
              <span
                class="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-gradient-to-br text-sm font-semibold text-white shadow-sm ring-2 ring-white dark:ring-slate-900"
                :class="[gradienteDoAvatar(u.nome), { 'opacity-50 grayscale': !u.ativo }]"
                aria-hidden="true"
              >
                {{ iniciais(u.nome) }}
              </span>
              <div class="min-w-0">
                <p class="flex items-center gap-2 truncate text-sm font-semibold text-slate-900 dark:text-slate-100" :class="{ 'text-slate-500 dark:text-slate-400': !u.ativo }">
                  {{ u.nome }}
                  <span v-if="souEu(u)" class="rounded-md bg-primary/10 px-1.5 py-0.5 text-[10px] font-semibold uppercase tracking-wide text-primary">Você</span>
                </p>
                <p class="truncate text-sm text-slate-500 dark:text-slate-400">{{ u.email }}</p>
              </div>
            </div>
          </td>

          <td class="px-6 py-4">
            <div class="flex max-w-xs flex-wrap gap-1.5" :class="{ 'opacity-60': !u.ativo }">
              <PerfilChip v-for="p in u.perfis" :key="p" :perfil="p" />
            </div>
          </td>

          <td class="px-6 py-4 text-sm text-slate-600 dark:text-slate-400">
            <span class="whitespace-nowrap">{{ tempoRelativo(u.ultimoLoginEm) }}</span>
            <div v-if="u.deveTrocarSenha || bloqueado(u)" class="mt-1 flex flex-wrap gap-1">
              <span v-if="bloqueado(u)" class="inline-flex rounded-md bg-red-50 dark:bg-red-500/10 px-1.5 py-0.5 text-[11px] font-medium text-red-700 dark:text-red-300 ring-1 ring-inset ring-red-200 dark:ring-red-500/30">Bloqueado</span>
              <span v-if="u.deveTrocarSenha" class="inline-flex rounded-md bg-amber-50 dark:bg-amber-500/10 px-1.5 py-0.5 text-[11px] font-medium text-amber-800 dark:text-amber-300 ring-1 ring-inset ring-amber-200 dark:ring-amber-500/30">Senha provisória</span>
            </div>
          </td>

          <td class="px-6 py-4">
            <div class="flex items-center gap-3">
              <ToggleSwitch
                :model-value="u.ativo"
                :label="`Acesso de ${u.nome}`"
                :loading="processando.has(u.id)"
                :disabled="souEu(u) || protegido(u)"
                :title="souEu(u) ? 'Você não pode inativar a sua própria conta' : protegido(u) ? MOTIVO_PROTEGIDO : undefined"
                @update:model-value="emit('alternar', u, $event)"
              />
              <span class="w-12 text-sm font-medium" :class="u.ativo ? 'text-emerald-700 dark:text-emerald-300' : 'text-slate-500 dark:text-slate-400'">
                {{ u.ativo ? 'Ativo' : 'Inativo' }}
              </span>
            </div>
          </td>

          <td class="px-6 py-4 text-right">
            <MenuAcoes :rotulo="`Ações para ${u.nome}`" :itens="itensDe(u)" :desabilitado="processando.has(u.id)" @selecionar="escolher(u, $event)" />
          </td>
        </tr>
      </tbody>
    </table>
    </div>

    <!-- ===================== celular: cartoes ===================== -->
    <ul class="divide-y divide-slate-100 dark:divide-slate-800 md:hidden" :class="{ 'opacity-60 transition-opacity': atualizando }">
      <template v-if="esqueleto">
        <li v-for="n in 4" :key="n" class="flex items-center gap-3 p-4" aria-busy="true">
          <div class="h-11 w-11 animate-pulse rounded-full bg-slate-200 dark:bg-slate-700" />
          <div class="flex-1 space-y-2">
            <div class="h-3.5 w-2/3 animate-pulse rounded bg-slate-200 dark:bg-slate-700" />
            <div class="h-3 w-full animate-pulse rounded bg-slate-100 dark:bg-slate-800" />
          </div>
          <div class="h-7 w-12 animate-pulse rounded-full bg-slate-100 dark:bg-slate-800" />
        </li>
      </template>

      <template v-for="g in grupos" v-else :key="g.chave">
        <li class="bg-slate-100/80 px-4 py-2 text-xs font-semibold uppercase tracking-wider text-slate-700 dark:bg-slate-800/60 dark:text-slate-300">
          {{ g.nome }} · {{ g.usuarios.length }}
        </li>
        <li v-for="u in g.usuarios" :key="u.id" class="space-y-3 p-4">
          <div class="flex items-center gap-3">
            <span
              class="flex h-11 w-11 shrink-0 items-center justify-center rounded-full bg-gradient-to-br text-sm font-semibold text-white shadow-sm"
              :class="[gradienteDoAvatar(u.nome), { 'opacity-50 grayscale': !u.ativo }]"
              aria-hidden="true"
            >
              {{ iniciais(u.nome) }}
            </span>
            <div class="min-w-0 flex-1">
              <p class="flex items-center gap-2 truncate text-sm font-semibold" :class="u.ativo ? 'text-slate-900 dark:text-slate-100' : 'text-slate-500 dark:text-slate-400'">
                {{ u.nome }}
                <span v-if="souEu(u)" class="rounded-md bg-primary/10 px-1.5 py-0.5 text-[10px] font-semibold uppercase text-primary">Você</span>
              </p>
              <p class="truncate text-sm text-slate-500 dark:text-slate-400">{{ u.email }}</p>
            </div>
            <ToggleSwitch
              :model-value="u.ativo"
              :label="`Acesso de ${u.nome}`"
              :loading="processando.has(u.id)"
              :disabled="souEu(u) || protegido(u)"
              @update:model-value="emit('alternar', u, $event)"
            />
          </div>
          <div class="flex flex-wrap items-center gap-1.5">
            <PerfilChip v-for="p in u.perfis" :key="p" :perfil="p" />
            <span v-if="bloqueado(u)" class="rounded-md bg-red-50 dark:bg-red-500/10 px-1.5 py-0.5 text-[11px] font-medium text-red-700 dark:text-red-300 ring-1 ring-inset ring-red-200 dark:ring-red-500/30">Bloqueado</span>
            <span v-if="u.deveTrocarSenha" class="rounded-md bg-amber-50 dark:bg-amber-500/10 px-1.5 py-0.5 text-[11px] font-medium text-amber-800 dark:text-amber-300 ring-1 ring-inset ring-amber-200 dark:ring-amber-500/30">Senha provisória</span>
          </div>
          <div class="flex items-center justify-between text-sm text-slate-500 dark:text-slate-400">
            <span>{{ tempoRelativo(u.ultimoLoginEm) }}</span>
            <MenuAcoes :rotulo="`Ações para ${u.nome}`" :itens="itensDe(u)" :desabilitado="processando.has(u.id)" @selecionar="escolher(u, $event)" />
          </div>
        </li>
      </template>
    </ul>
  </div>
</template>

<style scoped>
.barra {
  animation: deslizar 1.1s ease-in-out infinite;
}
@keyframes deslizar {
  0% { transform: translateX(-100%); }
  100% { transform: translateX(300%); }
}
</style>
