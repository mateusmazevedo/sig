<script lang="ts">
export interface ItemMenu {
  id: string
  rotulo: string
  icone?: 'editar' | 'chave'
  desabilitado?: boolean
  /** Explica por que o item esta desabilitado (aparece sob o rotulo). */
  dica?: string
}
let sequencia = 0
</script>

<script setup lang="ts">
import { nextTick, onBeforeUnmount, reactive, ref } from 'vue'

/**
 * Menu de contexto ("tres pontos"). O painel e teleportado para o <body> e posicionado por coordenadas:
 * dentro de uma tabela com rolagem ele seria cortado. Acessivel: role="menu", setas, Home/End, Esc e
 * clique fora fecham, e o foco volta ao botao.
 */
const props = defineProps<{ rotulo: string; itens: ItemMenu[]; desabilitado?: boolean }>()
const emit = defineEmits<{ selecionar: [id: string] }>()

const idMenu = `menu-acoes-${++sequencia}`
const aberto = ref(false)
const posicionado = ref(false)
const botao = ref<HTMLButtonElement | null>(null)
const menu = ref<HTMLElement | null>(null)
const pos = reactive({ top: 0, left: 0 })

function itensHabilitados(): HTMLElement[] {
  return [...(menu.value?.querySelectorAll<HTMLElement>('[role="menuitem"]:not([disabled])') ?? [])]
}

function posicionar() {
  if (!botao.value || !menu.value) return
  const b = botao.value.getBoundingClientRect()
  const m = menu.value.getBoundingClientRect()
  const margem = 8
  pos.left = Math.max(margem, Math.min(b.right - m.width, window.innerWidth - m.width - margem))
  const abaixo = b.bottom + 6
  pos.top = abaixo + m.height > window.innerHeight - margem ? Math.max(margem, b.top - m.height - 6) : abaixo
  posicionado.value = true
}

function aoPonteiro(e: PointerEvent) {
  const alvo = e.target as Node
  if (!menu.value?.contains(alvo) && !botao.value?.contains(alvo)) fechar(false)
}

function aoTeclar(e: KeyboardEvent) {
  const itens = itensHabilitados()
  const i = itens.indexOf(document.activeElement as HTMLElement)
  if (e.key === 'Escape') {
    e.preventDefault()
    e.stopPropagation()
    fechar()
  } else if (e.key === 'ArrowDown') {
    e.preventDefault()
    itens[(i + 1) % itens.length]?.focus()
  } else if (e.key === 'ArrowUp') {
    e.preventDefault()
    itens[(i - 1 + itens.length) % itens.length]?.focus()
  } else if (e.key === 'Home') {
    e.preventDefault()
    itens[0]?.focus()
  } else if (e.key === 'End') {
    e.preventDefault()
    itens[itens.length - 1]?.focus()
  } else if (e.key === 'Tab') {
    fechar(false)
  }
}

const fecharSemFoco = () => fechar(false)

async function abrir() {
  if (props.desabilitado) return
  posicionado.value = false
  aberto.value = true
  await nextTick()
  posicionar()
  itensHabilitados()[0]?.focus()
  document.addEventListener('pointerdown', aoPonteiro, true)
  document.addEventListener('keydown', aoTeclar, true)
  window.addEventListener('resize', fecharSemFoco)
  window.addEventListener('scroll', fecharSemFoco, true)
}

function fechar(devolverFoco = true) {
  if (!aberto.value) return
  aberto.value = false
  document.removeEventListener('pointerdown', aoPonteiro, true)
  document.removeEventListener('keydown', aoTeclar, true)
  window.removeEventListener('resize', fecharSemFoco)
  window.removeEventListener('scroll', fecharSemFoco, true)
  if (devolverFoco) botao.value?.focus()
}

function escolher(item: ItemMenu) {
  if (item.desabilitado) return
  fechar()
  emit('selecionar', item.id)
}

onBeforeUnmount(() => fechar(false))
</script>

<template>
  <button
    ref="botao"
    type="button"
    class="inline-flex h-10 w-10 items-center justify-center rounded-xl text-slate-500 dark:text-slate-400 transition hover:bg-slate-900/5 dark:hover:bg-white/10 hover:text-slate-900 dark:hover:text-slate-100 focus-visible:outline focus-visible:outline-2 focus-visible:outline-primary disabled:cursor-not-allowed disabled:opacity-30"
    :class="{ 'bg-slate-900/5 dark:bg-white/10 text-slate-900 dark:text-slate-100': aberto }"
    aria-haspopup="menu"
    :aria-expanded="aberto"
    :aria-controls="aberto ? idMenu : undefined"
    :aria-label="rotulo"
    :disabled="desabilitado"
    @click="aberto ? fechar() : abrir()"
  >
    <svg class="h-5 w-5" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
      <circle cx="12" cy="5" r="1.7" />
      <circle cx="12" cy="12" r="1.7" />
      <circle cx="12" cy="19" r="1.7" />
    </svg>
  </button>

  <Teleport to="body">
    <Transition name="menu">
      <div
        v-if="aberto"
        :id="idMenu"
        ref="menu"
        role="menu"
        :aria-label="rotulo"
        class="fixed z-50 vidro-modal w-64 origin-top-right rounded-xl p-2"
        :class="{ invisible: !posicionado }"
        :style="{ top: `${pos.top}px`, left: `${pos.left}px` }"
      >
        <button
          v-for="item in itens"
          :key="item.id"
          type="button"
          role="menuitem"
          :disabled="item.desabilitado"
          class="flex w-full items-start gap-3 rounded-lg px-3 py-2.5 text-left transition focus:bg-slate-900/5 dark:focus:bg-white/10 focus:outline-none enabled:hover:bg-slate-900/5 dark:enabled:hover:bg-white/10 disabled:cursor-not-allowed disabled:opacity-50"
          @click="escolher(item)"
        >
          <svg
            v-if="item.icone === 'editar'"
            class="mt-0.5 h-5 w-5 shrink-0 text-slate-500 dark:text-slate-400"
            viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"
          >
            <path d="M4 20h4L19 9a2.8 2.8 0 0 0-4-4L4 16v4Z" />
            <path d="m13.5 6.5 4 4" />
          </svg>
          <svg
            v-else-if="item.icone === 'chave'"
            class="mt-0.5 h-5 w-5 shrink-0 text-slate-500 dark:text-slate-400"
            viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"
          >
            <circle cx="8" cy="15" r="4" />
            <path d="m10.8 12.2 8.7-8.7M16 7l3 3M14 9l2 2" />
          </svg>
          <span class="min-w-0">
            <span class="block text-sm font-medium text-slate-900 dark:text-slate-100">{{ item.rotulo }}</span>
            <span v-if="item.desabilitado && item.dica" class="mt-0.5 block text-xs leading-snug text-slate-500 dark:text-slate-400">{{ item.dica }}</span>
          </span>
        </button>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.menu-enter-active,
.menu-leave-active {
  transition: opacity 0.14s ease, transform 0.18s cubic-bezier(0.22, 1, 0.36, 1);
}
.menu-enter-from,
.menu-leave-to {
  opacity: 0;
  transform: scale(0.96) translateY(-4px);
}
</style>
