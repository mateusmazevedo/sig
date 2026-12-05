<script setup lang="ts">
import { computed, ref } from 'vue'
import LogoSig from '@/components/brand/LogoSig.vue'

/**
 * Logo oficial do SIG. Tres arquivos em public/ (todos recortados do mesmo logo, fundo transparente):
 *  - logo-sig.png         horizontal: escudo + "SIG" + "Sistema de Inteligencia Gerencial" (~3,6:1)
 *  - logo-sig-escudo.png  so o escudo
 *  - logo-sig-nome.png    "SIG" CENTRALIZADO sobre a frase (~3,6:1)
 *
 * `empilhado`: escudo em cima, nome centralizado embaixo (login e hero). Sem `empilhado`: o horizontal
 * (cabecalho, onde a altura e pequena). Se algum arquivo faltar, cai no horizontal e, por ultimo, no escudo
 * em SVG (LogoSig): a tela nunca fica com icone de imagem quebrada.
 *  - decorativa: o logo aparece mais de uma vez na tela: a copia repetida vai sem alt.
 */
const props = withDefaults(
  defineProps<{ tamanho?: 'login' | 'hero' | 'grande' | 'medio' | 'pequeno'; empilhado?: boolean; decorativa?: boolean }>(),
  { tamanho: 'grande', empilhado: false, decorativa: false },
)

// Caminhos em variaveis (e nao src="/logo-sig.png" no template): o compilador do Vue transformaria o atributo
// estatico em `import` e o build INTEIRO quebraria se o arquivo nao existisse. Assim e resolvido ao carregar.
const URL_HORIZONTAL = '/logo-sig.png'
const URL_ESCUDO = '/logo-sig-escudo.png'
const URL_NOME = '/logo-sig-nome.png'

const empilhadoFalhou = ref(false)
const horizontalFalhou = ref(false)

const ALTURA = { login: 'h-24', hero: 'h-24 sm:h-28 lg:h-32', grande: 'h-24', medio: 'h-20', pequeno: 'h-10' } as const
const PX = { login: 96, hero: 96, grande: 96, medio: 80, pequeno: 40 } as const
// empilhado: escudo (altura) e nome (largura) crescem juntos
// login: cabe numa tela so (celular compacto; ao lado do card no desktop, bem maior)
const ESCUDO = { login: 'h-[clamp(2.75rem,10dvh,6rem)] sm:h-24 lg:h-44', hero: 'h-28 sm:h-32', grande: 'h-24 sm:h-28', medio: 'h-20', pequeno: 'h-12' } as const
const NOME = { login: 'w-[clamp(9rem,26dvh,11rem)] sm:w-60 lg:w-[26rem]', hero: 'w-64 sm:w-72', grande: 'w-56 sm:w-64', medio: 'w-48', pequeno: 'w-40' } as const

// O logo foi feito para fundo escuro (o "SIG" e a frase sao claros). No claro, uma sombra fina escura
// da contorno e mantem a leitura; no escuro, a sombra some.
const SOMBRA = 'drop-shadow-[0_1px_2px_rgb(15_23_42/0.6)] dark:drop-shadow-none'

const alt = computed(() => (props.decorativa ? '' : 'SIG - Sistema de Inteligência Gerencial'))
const mostrarEmpilhado = computed(() => props.empilhado && !empilhadoFalhou.value)
</script>

<template>
  <span v-if="mostrarEmpilhado" class="inline-flex flex-col items-center gap-2 sm:gap-4" :role="decorativa ? undefined : 'img'" :aria-label="decorativa ? undefined : alt">
    <img
      :src="URL_ESCUDO"
      alt=""
      aria-hidden="true"
      class="w-auto select-none object-contain"
      :class="[ESCUDO[tamanho], SOMBRA]"
      draggable="false"
      decoding="async"
      @error="empilhadoFalhou = true"
    />
    <img
      :src="URL_NOME"
      alt=""
      aria-hidden="true"
      class="h-auto max-w-full select-none object-contain"
      :class="[NOME[tamanho], SOMBRA]"
      draggable="false"
      decoding="async"
      @error="empilhadoFalhou = true"
    />
  </span>
  <img
    v-else-if="!horizontalFalhou"
    :src="URL_HORIZONTAL"
    :alt="alt"
    :aria-hidden="decorativa || undefined"
    class="w-auto max-w-full select-none object-contain"
    :class="[ALTURA[tamanho], SOMBRA]"
    draggable="false"
    decoding="async"
    @error="horizontalFalhou = true"
  />
  <LogoSig v-else :tamanho="PX[tamanho]" :nome="false" />
</template>
