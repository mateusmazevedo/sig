/** "Maria de Souza Lima" -> "ML". Considera so palavras que comecam com letra ("(master)" e "-" ficam de fora). */
export function iniciais(nome: string): string {
  const palavras = nome.trim().split(/\s+/).filter((p) => /^\p{L}/u.test(p))
  if (palavras.length === 0) return '?'
  const primeira = palavras[0]!.charAt(0)
  const ultima = palavras.length > 1 ? palavras[palavras.length - 1]!.charAt(0) : ''
  return (primeira + ultima).toUpperCase()
}

// FLAT: avatar chapado em tons de grafite e azul-marinho (a classe bg-gradient-to-br continua valida, mas sem variacao)
const PALETA = [
  'from-slate-700 to-slate-700',
  'from-slate-600 to-slate-600',
  'from-blue-900 to-blue-900',
  'from-slate-800 to-slate-800',
  'from-zinc-700 to-zinc-700',
  'from-neutral-700 to-neutral-700',
]

/** Cor estavel por pessoa: o mesmo nome sempre tem o mesmo avatar. */
export function gradienteDoAvatar(nome: string): string {
  let h = 0
  for (const c of nome) h = (h * 31 + c.charCodeAt(0)) >>> 0
  return PALETA[h % PALETA.length]!
}

const rtf = new Intl.RelativeTimeFormat('pt-BR', { numeric: 'auto' })

/** "agora mesmo", "há 5 minutos", "ontem", "há 3 semanas"; acima de ~2 meses a data. */
export function tempoRelativo(iso: string | null | undefined, agora = Date.now()): string {
  if (!iso) return 'Nunca acessou'
  const ms = new Date(iso).getTime()
  if (Number.isNaN(ms)) return '—'
  const seg = Math.round((ms - agora) / 1000)
  const abs = Math.abs(seg)
  if (abs < 45) return 'agora mesmo'
  if (abs < 3600) return rtf.format(Math.round(seg / 60), 'minute')
  if (abs < 86400) return rtf.format(Math.round(seg / 3600), 'hour')
  if (abs < 86400 * 7) return rtf.format(Math.round(seg / 86400), 'day')
  if (abs < 86400 * 60) return rtf.format(Math.round(seg / (86400 * 7)), 'week')
  return new Date(iso).toLocaleDateString('pt-BR')
}

/** "11222333000181" -> "11.222.333/0001-81" (parcial enquanto digita). */
export function formatarCnpj(valor: string): string {
  const d = valor.replace(/\D/g, '').slice(0, 14)
  return d
    .replace(/^(\d{2})(\d)/, '$1.$2')
    .replace(/^(\d{2})\.(\d{3})(\d)/, '$1.$2.$3')
    .replace(/\.(\d{3})(\d)/, '.$1/$2')
    .replace(/(\d{4})(\d)/, '$1-$2')
}

export const apenasDigitos = (valor: string) => valor.replace(/\D/g, '')

/**
 * Celular brasileiro, parcial enquanto digita: "(98) 98888-7777" (11 digitos) ou "(98) 3333-4444" (10).
 * Limita a 11 digitos. Quem chama guarda so os digitos (apenasDigitos).
 */
export function formatarCelular(valor: string): string {
  const d = apenasDigitos(valor).slice(0, 11)
  if (d.length === 0) return ''
  if (d.length <= 2) return `(${d}`
  if (d.length <= 6) return `(${d.slice(0, 2)}) ${d.slice(2)}`
  if (d.length <= 10) return `(${d.slice(0, 2)}) ${d.slice(2, 6)}-${d.slice(6)}`
  return `(${d.slice(0, 2)}) ${d.slice(2, 7)}-${d.slice(7)}`
}

/** DDD + numero: 10 ou 11 digitos, sem zero no DDD (mesma regra do banco). */
export const celularValido = (valor: string) => /^[1-9]\d{9,10}$/.test(apenasDigitos(valor))

export const emailValido = (email: string) => /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(email.trim())
