import type { Papel } from '@/types/api'

/** Claims do JWT emitido pelo proprio SIG (ver JwtService no backend). */
export interface JwtClaims {
  sub: string
  exp: number
  name?: string
  email?: string
  tenant_id?: string
  roles?: string[]
  fornecedor_cnpj?: string
  /** true enquanto a senha for provisoria (bootstrap ou redefinicao por um administrador). */
  trocar_senha?: boolean
}

/**
 * Le as claims do JWT SEM verificar assinatura. Serve so para a interface (nome, papeis, expiracao);
 * quem autoriza de verdade e o backend, que valida a assinatura em toda requisicao.
 */
export function decodificarJwt(token: string): JwtClaims | null {
  const partes = token.split('.')
  if (partes.length !== 3) return null
  try {
    const base64 = partes[1]!.replace(/-/g, '+').replace(/_/g, '/')
    const binario = atob(base64.padEnd(Math.ceil(base64.length / 4) * 4, '='))
    const json = new TextDecoder().decode(Uint8Array.from(binario, (c) => c.charCodeAt(0)))
    const claims = JSON.parse(json) as JwtClaims
    return typeof claims.exp === 'number' ? claims : null
  } catch {
    return null
  }
}

export function expirou(claims: JwtClaims, folgaSegundos = 10, agora = Date.now()): boolean {
  return claims.exp * 1000 <= agora + folgaSegundos * 1000
}

export function papeisDe(claims: JwtClaims | null): Papel[] {
  return (claims?.roles ?? []) as Papel[]
}
