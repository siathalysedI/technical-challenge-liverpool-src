import type { components } from './schema'

export type Problema = components['schemas']['Problema']

/** Base de la API: el servidor del contrato, salvo que se indique otra por ambiente. */
export const API_BASE =
  import.meta.env.VITE_API_BASE ?? 'https://api.liverpool-pedidos.example'

/** Las dos familias de 409 del contrato: versión optimista vs Idempotency-Key. */
export type Conflicto = 'version' | 'idempotencia'

export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly problema: Problema,
    readonly conflicto?: Conflicto,
  ) {
    super(problema.title)
    this.name = 'ApiError'
  }
}

export function cabeceras(extras?: Record<string, string>): Record<string, string> {
  const token = import.meta.env.VITE_OIDC_TOKEN
  return {
    'content-type': 'application/json',
    ...(token ? { authorization: `bearer ${token}` } : {}),
    ...extras,
  }
}

async function leerProblema(respuesta: Response): Promise<Problema> {
  try {
    return (await respuesta.json()) as Problema
  } catch {
    return {
      type: 'about:blank',
      title: respuesta.statusText || `Error ${respuesta.status}`,
      status: respuesta.status,
    }
  }
}

/** El type URI del problema (RFC 7807) clasifica el 409; si no trae pista, manda la operación. */
function claseConflicto(problema: Problema, porDefecto: Conflicto): Conflicto {
  const tipo = problema.type ?? ''
  if (tipo.includes('idempotencia')) return 'idempotencia'
  if (tipo.includes('version')) return 'version'
  return porDefecto
}

export async function pedir<T>(
  ruta: string,
  opciones: RequestInit,
  conflictoPorDefecto: Conflicto = 'version',
): Promise<T> {
  const respuesta = await fetch(`${API_BASE}${ruta}`, opciones)
  if (!respuesta.ok) {
    const problema = await leerProblema(respuesta)
    throw new ApiError(
      respuesta.status,
      problema,
      respuesta.status === 409 ? claseConflicto(problema, conflictoPorDefecto) : undefined,
    )
  }
  return (await respuesta.json()) as T
}
