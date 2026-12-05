import { getCurrentInstance, onMounted, ref, type Ref } from 'vue'
import { ApiError } from '@/services/api'

export interface ModuloFiscal<T> {
  dados: Ref<T | null>
  carregando: Ref<boolean>
  /** Falha de rede ou do servidor (qualquer coisa que nao seja "sem dados"). */
  erro: Ref<boolean>
  /** 404: o municipio ainda nao tem dados carregados. */
  vazio: Ref<boolean>
  carregar: () => Promise<void>
}

/** Carrega um modulo fiscal ao montar a tela e expoe os quatro estados (carregando, erro, vazio, com dados). */
export function useModuloFiscal<T>(buscar: () => Promise<T>): ModuloFiscal<T> {
  const dados = ref<T | null>(null) as Ref<T | null>
  const dentroDeComponente = getCurrentInstance() !== null
  const carregando = ref(dentroDeComponente) // na tela ja nasce carregando: sem piscar um quadro vazio
  const erro = ref(false)
  const vazio = ref(false)

  async function carregar() {
    carregando.value = true
    erro.value = false
    vazio.value = false
    try {
      dados.value = await buscar()
    } catch (e) {
      dados.value = null
      if (e instanceof ApiError && e.status === 404) vazio.value = true
      else erro.value = true
    } finally {
      carregando.value = false
    }
  }

  if (dentroDeComponente) onMounted(carregar) // fora de um componente (testes) quem chama dispara carregar()
  return { dados, carregando, erro, vazio, carregar }
}
