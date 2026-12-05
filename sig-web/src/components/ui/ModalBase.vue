<script setup lang="ts">
import { ref, toRef } from 'vue'
import { useDialogo } from '@/composables/useDialogo'

const props = withDefaults(
  defineProps<{
    aberto: boolean
    /** id do titulo (aria-labelledby). */
    tituloId: string
    /** true: so fecha por uma acao explicita (sem Esc nem clique no fundo). */
    persistente?: boolean
    largura?: string
  }>(),
  { largura: 'max-w-md' },
)

const emit = defineEmits<{ fechar: [] }>()

const painel = ref<HTMLElement | null>(null)
useDialogo(toRef(props, 'aberto'), painel, () => emit('fechar'), () => props.persistente === true)

function cliqueNoFundo() {
  if (!props.persistente) emit('fechar')
}
</script>

<template>
  <Teleport to="body">
    <Transition name="modal">
      <div v-if="aberto" class="fixed inset-0 z-40 flex items-end justify-center p-0 sm:items-center sm:p-6">
        <!-- fundo: escurece e desfoca a pagina (efeito de vidro) -->
        <div class="modal-fundo absolute inset-0 bg-slate-950/50 backdrop-blur-sm" aria-hidden="true" @click="cliqueNoFundo" />

        <div
          ref="painel"
          role="dialog"
          aria-modal="true"
          :aria-labelledby="tituloId"
          tabindex="-1"
          class="modal-painel relative max-h-[92dvh] w-full overflow-y-auto vidro-modal rounded-t-2xl p-6 focus:outline-none sm:rounded-2xl sm:p-8"
          :class="largura"
        >
          <slot />
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.modal-enter-active,
.modal-leave-active {
  transition: opacity 0.25s ease;
}
.modal-enter-active .modal-painel,
.modal-leave-active .modal-painel {
  transition: transform 0.3s cubic-bezier(0.22, 1, 0.36, 1), opacity 0.25s ease;
}
.modal-enter-from,
.modal-leave-to {
  opacity: 0;
}
.modal-enter-from .modal-painel,
.modal-leave-to .modal-painel {
  opacity: 0;
  transform: translateY(24px) scale(0.97);
}
</style>
