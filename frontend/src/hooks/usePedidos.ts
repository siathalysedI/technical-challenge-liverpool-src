import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { buscarPedidos, type BusquedaPedidos } from '../api/pedidos'

/** Lista paginada; la página nueva llega antes de soltar la anterior (keepPreviousData). */
export function usePedidos(busqueda: BusquedaPedidos | null) {
  return useQuery({
    queryKey: ['pedidos', busqueda],
    queryFn: () => {
      if (!busqueda) throw new Error('busqueda requerida')
      return buscarPedidos(busqueda)
    },
    enabled: busqueda !== null,
    placeholderData: keepPreviousData,
  })
}
