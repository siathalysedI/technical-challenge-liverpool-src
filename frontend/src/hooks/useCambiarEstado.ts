import { useMutation, useQueryClient } from '@tanstack/react-query'
import { cambiarEstado, type CambioEstado } from '../api/pedidos'
import { ApiError } from '../api/client'

/**
 * Cambio de estado con concurrencia optimista. retry 0: reintentar a ciegas
 * una escritura con versionEsperada caduca solo fabrica conflictos.
 * Ante 409 de versión se invalida la consulta del pedido para recargar la
 * versión vigente; el aviso lo muestra la pantalla con mensajeError.
 */
export function useCambiarEstado(id: string) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (cambio: CambioEstado) => cambiarEstado(id, cambio),
    retry: 0,
    onSuccess: (pedido) => {
      queryClient.setQueryData(['pedido', id], pedido)
      void queryClient.invalidateQueries({ queryKey: ['pedidos'] })
    },
    onError: (error) => {
      if (error instanceof ApiError && error.status === 409 && error.conflicto === 'version') {
        void queryClient.invalidateQueries({ queryKey: ['pedido', id] })
      }
    },
  })
}
