/// <reference types="vite/client" />
/// <reference types="vite-plugin-pwa/client" />

interface ImportMetaEnv {
  readonly VITE_API_URL?: string
  /** Dominio do SIG em producao (ex.: sig.exemplo.gov.br): "rosario.sig.exemplo.gov.br" => municipio "rosario". */
  readonly VITE_BASE_DOMAIN?: string
  /** So em desenvolvimento: municipio padrao quando o host e localhost. */
  readonly VITE_DEFAULT_TENANT?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
