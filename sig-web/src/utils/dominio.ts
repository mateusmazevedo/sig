/** Rotulo DNS valido: o mesmo criterio do backend (DominioResolver). */
const VALIDO = /^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$/

export interface OpcoesDominio {
  /** Dominio do SIG, ex.: "sig.exemplo.gov.br". "rosario.sig.exemplo.gov.br" => "rosario". */
  dominioBase?: string
  /** Subdominio forcado (so em desenvolvimento, via ?dominio=). */
  override?: string | null
  /** Subdominio padrao (so em desenvolvimento, onde nao ha subdominio: localhost). */
  padrao?: string
}

/**
 * Descobre de qual municipio e esta tela. Em producao so conta o hostname: ?dominio= e padrao ficam
 * de fora para um link forjado nao conseguir apontar o login para outro municipio.
 */
export function extrairSubdominio(hostname: string, opcoes: OpcoesDominio = {}): string | null {
  const override = opcoes.override?.trim().toLowerCase()
  if (override && VALIDO.test(override)) return override

  const host = hostname.trim().toLowerCase()
  const base = opcoes.dominioBase?.trim().toLowerCase()
  if (base) {
    const sufixo = `.${base}`
    if (host.endsWith(sufixo)) {
      const rotulo = host.slice(0, -sufixo.length)
      return VALIDO.test(rotulo) ? rotulo : null // "a.b.base" (dois niveis) nao e municipio
    }
  }
  const padrao = opcoes.padrao?.trim().toLowerCase()
  return padrao && VALIDO.test(padrao) ? padrao : null
}

/** Municipio usado em localhost/127.0.0.1 quando nao ha VITE_DEFAULT_TENANT nem ?dominio=. */
export const MUNICIPIO_PADRAO_LOCAL = 'saoluis'

/** Hosts de loopback: maquina do desenvolvedor, nunca um municipio real. */
export function ehHostLocal(hostname: string): boolean {
  const host = hostname.trim().toLowerCase()
  return host === 'localhost' || host === '127.0.0.1' || host === '[::1]' || host === '::1'
}

export interface AmbienteDominio {
  hostname: string
  search: string
  dominioBase?: string
  defaultTenant?: string
  emDev: boolean
}

/**
 * Regras de resolucao do municipio da tela de login:
 *  1. subdominio do municipio (rosario.sig.exemplo.gov.br) ou ?dominio= vencem, nessa ordem;
 *  2. em localhost/127.0.0.1 sem nada disso, cai no municipio padrao (VITE_DEFAULT_TENANT ou saoluis);
 *  3. em qualquer outro host, sem subdominio valido, nao ha municipio (tela "Municipio nao encontrado").
 * ?dominio= e o padrao de ambiente so valem em desenvolvimento ou em loopback: em um host real,
 * um link forjado nao consegue apontar o login para outro municipio.
 */
export function resolverMunicipio(a: AmbienteDominio): string | null {
  const local = ehHostLocal(a.hostname)
  const aceitaOverride = a.emDev || local
  const override = aceitaOverride ? new URLSearchParams(a.search).get('dominio') : null
  let padrao: string | undefined
  if (local) padrao = a.defaultTenant || MUNICIPIO_PADRAO_LOCAL
  else if (a.emDev) padrao = a.defaultTenant
  return extrairSubdominio(a.hostname, { dominioBase: a.dominioBase, override, padrao })
}

/** Municipio da pagina atual, com as regras de ambiente aplicadas. */
export function subdominioAtual(): string | null {
  return resolverMunicipio({
    hostname: window.location.hostname,
    search: window.location.search,
    dominioBase: import.meta.env.VITE_BASE_DOMAIN,
    defaultTenant: import.meta.env.VITE_DEFAULT_TENANT,
    emDev: import.meta.env.DEV,
  })
}
