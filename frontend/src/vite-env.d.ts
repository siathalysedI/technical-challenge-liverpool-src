/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** Token de acceso OIDC (bearer) por ambiente; nunca se hardcodea. */
  readonly VITE_OIDC_TOKEN?: string
  readonly VITE_API_BASE?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
