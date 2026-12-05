import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

/** Um processo enfileirado nesta sessao (arrastado para a direita no Modo Despacho). */
export interface ItemCarrinho {
  processoId: string
  numero: string
  assunto: string
  valor: number | null
  contratoNumero: string | null
  fornecedor: string | null
}

/**
 * Carrinho de assinatura: o que o prefeito enfileirou nesta sessao da página. Vive na memoria (some ao
 * recarregar), de proposito: o lote so existe quando ele revisa e assina.
 */
export const useCarrinhoAssinatura = defineStore('carrinhoAssinatura', () => {
  const itens = ref<ItemCarrinho[]>([])

  const quantidade = computed(() => itens.value.length)
  const total = computed(() => itens.value.reduce((soma, i) => soma + (i.valor ?? 0), 0))

  function adicionar(item: ItemCarrinho) {
    if (!itens.value.some((i) => i.processoId === item.processoId)) itens.value.push(item)
  }

  function remover(processoId: string) {
    itens.value = itens.value.filter((i) => i.processoId !== processoId)
  }

  function limpar() {
    itens.value = []
  }

  return { itens, quantidade, total, adicionar, remover, limpar }
})
