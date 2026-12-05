import { defineStore } from 'pinia'
import { ref } from 'vue'

export type TipoNotificacao = 'erro' | 'aviso' | 'info' | 'sucesso'

export interface Notificacao {
  id: number
  tipo: TipoNotificacao
  titulo?: string
  mensagem: string
}

const DURACAO_MS: Record<TipoNotificacao, number> = { erro: 9000, aviso: 9000, info: 5000, sucesso: 4000 }

/** Alertas de UI padronizados: o interceptor HTTP e as telas falam com o usuario por aqui. */
export const useNotificationStore = defineStore('notificacoes', () => {
  const itens = ref<Notificacao[]>([])
  let seq = 0

  function remover(id: number) {
    itens.value = itens.value.filter((n) => n.id !== id)
  }

  function notificar(tipo: TipoNotificacao, mensagem: string, titulo?: string) {
    // a mesma mensagem ja na tela (ex.: varias requisicoes falhando juntas) nao se repete
    if (itens.value.some((n) => n.tipo === tipo && n.mensagem === mensagem)) return
    const id = ++seq
    itens.value.push({ id, tipo, titulo, mensagem })
    setTimeout(() => remover(id), DURACAO_MS[tipo])
  }

  return {
    itens,
    remover,
    notificar,
    erro: (mensagem: string, titulo?: string) => notificar('erro', mensagem, titulo),
    aviso: (mensagem: string, titulo?: string) => notificar('aviso', mensagem, titulo),
    info: (mensagem: string, titulo?: string) => notificar('info', mensagem, titulo),
    sucesso: (mensagem: string, titulo?: string) => notificar('sucesso', mensagem, titulo),
  }
})
