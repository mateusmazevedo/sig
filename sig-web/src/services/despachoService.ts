import { api } from '@/services/api'
import type { FilaDespacho } from '@/types/api'

export const buscarFilaDespacho = (limite = 20) =>
  api.get<FilaDespacho>('/api/v1/despachos/fila', { params: { limite } }).then((r) => r.data)
