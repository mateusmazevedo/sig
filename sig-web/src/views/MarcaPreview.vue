<script setup lang="ts">
import { onBeforeUnmount, onMounted, reactive } from 'vue'
import MarcaS1 from '@/components/brand/previa/MarcaS1.vue'
import MarcaS2 from '@/components/brand/previa/MarcaS2.vue'
import MarcaS3 from '@/components/brand/previa/MarcaS3.vue'

/**
 * PREVIA TEMPORARIA das marcas "S" para o SIG (rota /marca-preview). Nao substitui o logo oficial.
 * Cada tile tem o proprio tema: o botao alterna so aquele tile. O tile escuro usa a classe `dark`,
 * entao as variantes dark: funcionam dentro dele sem depender do modo global da aplicacao.
 */
const OPCOES = [
  { id: 'estrutural', titulo: 'Opção 1 · S Estrutural', nota: 'Blocos de ângulo reto; o miolo em verde marca o eixo.', marca: MarcaS1 },
  { id: 'modular', titulo: 'Opção 2 · S Modular', nota: 'Segmentos arredondados conectados; o eixo central em verde.', marca: MarcaS2 },
  { id: 'minimalista', titulo: 'Opção 3 · S Minimalista', nota: 'Traço contínuo de cantos vivos com ponto de precisão em verde.', marca: MarcaS3 },
] as const

type Tamanho = 'login' | 'topo'

/** Estado de cada tile. Padrao: login sobre claro, topo sobre escuro (os dois temas aparecem de cara). */
const escuros = reactive<Record<string, boolean>>({})
for (const op of OPCOES) {
  escuros[`${op.id}-login`] = false
  escuros[`${op.id}-topo`] = true
}

function chave(id: string, tamanho: Tamanho) {
  return `${id}-${tamanho}`
}

function alternar(id: string, tamanho: Tamanho) {
  escuros[chave(id, tamanho)] = !escuros[chave(id, tamanho)]
}

// A pagina e sempre clara por fora (fundo e texto explicitos); o `dark` do <html> seria herdado pelos tiles
// claros e trocaria a cor deles. Por isso ele sai enquanto a previa esta aberta e volta ao sair.
let eraEscuro = false
onMounted(() => {
  const raiz = document.documentElement
  eraEscuro = raiz.classList.contains('dark')
  raiz.classList.remove('dark')
})
onBeforeUnmount(() => {
  if (eraEscuro) document.documentElement.classList.add('dark')
})
</script>

<template>
  <div class="min-h-dvh bg-slate-100 px-4 py-10 text-slate-900 sm:px-8">
    <header class="mx-auto max-w-5xl">
      <p class="text-xs font-semibold uppercase tracking-[0.18em] text-slate-500">Prévia · marca do SIG</p>
      <h1 class="mt-2 text-2xl font-semibold tracking-tight">Três opções de "S" geométrico</h1>
      <p class="mt-2 max-w-2xl text-sm text-slate-600">
        Cada opção aparece em tamanho de login (empilhada) e em tamanho compacto de topo (horizontal). Use o botão de cada tile para
        trocar o fundo entre claro e escuro. Esta página é temporária: o logo oficial continua em uso.
      </p>
    </header>

    <div class="mx-auto mt-10 max-w-5xl space-y-12">
      <section v-for="op in OPCOES" :key="op.id" :aria-labelledby="`titulo-${op.id}`">
        <h2 :id="`titulo-${op.id}`" class="text-lg font-semibold">{{ op.titulo }}</h2>
        <p class="mt-1 text-sm text-slate-600">{{ op.nota }}</p>

        <div class="mt-5 grid gap-6 md:grid-cols-2">
          <!-- um tile por tamanho: o tema de cada um se alterna sozinho -->
          <div
            v-for="tamanho in ['login', 'topo'] as Tamanho[]"
            :key="tamanho"
            :class="[
              'flex flex-col rounded-2xl p-6 ring-1 ring-inset ring-slate-900/10 transition-colors',
              escuros[chave(op.id, tamanho)] ? 'dark bg-slate-950' : 'bg-white',
            ]"
          >
            <div class="flex items-center justify-between gap-3">
              <span class="text-[11px] font-semibold uppercase tracking-[0.14em] text-slate-500 dark:text-slate-400">
                {{ tamanho === 'login' ? 'Tamanho de login' : 'Topo compacto' }}
              </span>
              <button
                type="button"
                class="rounded-full px-3 py-1 text-xs font-medium ring-1 ring-inset ring-slate-900/15 text-slate-700 hover:bg-slate-900/5 dark:text-slate-200 dark:ring-white/20 dark:hover:bg-white/10"
                :aria-label="`Alternar tema deste tile (${tamanho === 'login' ? 'login' : 'topo'}, ${op.titulo})`"
                @click="alternar(op.id, tamanho)"
              >
                {{ escuros[chave(op.id, tamanho)] ? 'Ver no claro' : 'Ver no escuro' }}
              </button>
            </div>

            <div class="flex flex-1 items-center justify-center py-10">
              <!-- login: marca empilhada sobre o nome -->
              <div v-if="tamanho === 'login'" class="flex flex-col items-center text-center">
                <component :is="op.marca" class="h-16 w-16 text-slate-900 dark:text-white" />
                <div class="mt-4 text-3xl font-bold tracking-[0.2em] text-slate-900 dark:text-white">SIG</div>
                <div class="mt-2 text-[11px] font-medium uppercase tracking-[0.18em] text-slate-500 dark:text-slate-400">
                  Inteligência Gerencial
                </div>
              </div>

              <!-- topo: marca e nome lado a lado, como no cabecalho -->
              <div v-else class="inline-flex select-none items-center gap-3">
                <component :is="op.marca" class="h-9 w-9 shrink-0 text-slate-900 dark:text-white" />
                <div class="leading-none">
                  <div class="text-xl font-bold tracking-[0.18em] text-slate-900 dark:text-white">SIG</div>
                  <div class="mt-1 text-[10px] font-medium uppercase tracking-[0.14em] text-slate-500 dark:text-slate-400">
                    Inteligência Gerencial
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </section>
    </div>
  </div>
</template>
