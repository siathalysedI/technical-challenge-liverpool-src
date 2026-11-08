import { ApiError } from './client'

/** Textos visibles por familia de error. Los dos 409 se muestran distinto a propósito. */
export function mensajeError(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 409 && error.conflicto === 'idempotencia') {
      return 'Esta intención ya fue registrada (Idempotency-Key en conflicto); no se creó un pedido duplicado.'
    }
    if (error.status === 409) {
      return 'El pedido cambió, recargando.'
    }
    if (error.status === 422) {
      return `Transición no permitida: ${error.problema.detail ?? error.problema.title}`
    }
    return `${error.problema.title} (${error.status})`
  }
  return 'Error de red inesperado.'
}
