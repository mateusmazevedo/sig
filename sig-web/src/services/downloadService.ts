import { api, ApiError } from '@/services/api'

/** Nome do arquivo vindo do Content-Disposition (filename="x.pdf" ou filename*=UTF-8''x.pdf); sem ele, o padrao. */
export function nomeDoArquivo(disposicao: string | undefined, padrao: string): string {
  if (!disposicao) return padrao
  const estendido = /filename\*=(?:UTF-8'')?([^;]+)/i.exec(disposicao)
  if (estendido?.[1]) {
    try {
      return decodeURIComponent(estendido[1].trim().replace(/^"|"$/g, ''))
    } catch {
      /* cai no filename simples */
    }
  }
  const simples = /filename="?([^";]+)"?/i.exec(disposicao)
  return simples?.[1]?.trim() || padrao
}

/**
 * Baixa um relatorio PDF do backend. A requisicao leva o JWT (por isso nao e um simples <a href>) e o arquivo e
 * entregue pelo navegador a partir de um Blob local, sem ficar guardado em lugar nenhum. Erros viram ApiError:
 * como o corpo de erro tambem chega como Blob, o status e o que importa (403, 404, 5xx).
 */
export async function baixarPdf(rota: string, params: Record<string, string | undefined> | undefined, nomePadrao: string): Promise<void> {
  const resposta = await api.get<Blob>(rota, { params, responseType: 'blob', silent: true, timeout: 60_000 })
  const nome = nomeDoArquivo(resposta.headers?.['content-disposition'] as string | undefined, nomePadrao)
  const url = URL.createObjectURL(new Blob([resposta.data], { type: 'application/pdf' }))
  try {
    const a = document.createElement('a')
    a.href = url
    a.download = nome
    a.rel = 'noopener'
    document.body.appendChild(a)
    a.click()
    a.remove()
  } finally {
    setTimeout(() => URL.revokeObjectURL(url), 10_000)
  }
}

/** Mensagem ao usuario quando o download falha (sem expor detalhe interno). */
export function mensagemDeFalhaDoDownload(e: unknown): string {
  if (e instanceof ApiError) {
    if (e.status === 403) return 'Você não tem permissão para exportar este relatório.'
    if (e.status === 404) return 'Não há dados para exportar neste momento.'
    if (e.status === 0) return 'Sem conexão com o servidor. Verifique sua internet e tente novamente.'
  }
  return 'Não foi possível gerar o PDF. Tente novamente em instantes.'
}
