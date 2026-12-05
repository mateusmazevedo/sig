/**
 * Regra do modo claro/escuro (pura, sem Vue nem DOM: facil de testar e igual ao public/modo-cor.js).
 *
 *  - "light" / "dark" guardados = ESCOLHA MANUAL da pessoa. E absoluta: vale ate ela mudar, mesmo que o
 *    sistema operacional troque de modo.
 *  - Nada guardado = ela nunca escolheu; so ai o app acompanha o sistema.
 *  - Qualquer outro valor (inclusive o "auto" que versoes antigas gravavam) conta como "nunca escolheu".
 */
export type Escolha = 'light' | 'dark'

export const CHAVE_MODO_COR = 'sig:modo-cor'

export function lerEscolha(armazenado: string | null | undefined): Escolha | null {
  return armazenado === 'light' || armazenado === 'dark' ? armazenado : null
}

/** escuro? A escolha manual vence; sem escolha, vale o sistema. */
export function resolverEscuro(escolha: Escolha | null, sistemaEscuro: boolean): boolean {
  return escolha === null ? sistemaEscuro : escolha === 'dark'
}
