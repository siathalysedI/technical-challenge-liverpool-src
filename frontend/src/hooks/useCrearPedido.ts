import { useMutation, useQueryClient } from '@tanstack/react-query'
import { crearPedido, type PedidoCreacion } from '../api/pedidos'

export interface IntencionCreacion {
  pedido: PedidoCreacion
  /**
   * Nace con el formulario (crypto.randomUUID al montar) y se reenvía tal cual
   * en cada reintento de la MISMA intención; reintentos de red no duplican el pedido.
   */
  idempotencyKey: string
}

export function useCrearPedido() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ pedido, idempotencyKey }: IntencionCreacion) =>
      crearPedido(pedido, idempotencyKey),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['pedidos'] })
    },
  })
}
