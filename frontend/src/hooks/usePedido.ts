import { useQuery } from '@tanstack/react-query'
import { obtenerPedido } from '../api/pedidos'

export function usePedido(id: string) {
  return useQuery({
    queryKey: ['pedido', id],
    queryFn: () => obtenerPedido(id),
  })
}
