import type { components } from './schema'
import { API_BASE, cabeceras, pedir } from './client'

export type Pedido = components['schemas']['Pedido']
export type Estado = components['schemas']['Estado']
export type Canal = components['schemas']['Canal']
export type Linea = components['schemas']['Linea']
export type PedidoCreacion = components['schemas']['PedidoCreacion']
export type CambioEstado = components['schemas']['CambioEstado']
export type PaginaPedidos = components['schemas']['PaginaPedidos']

export interface BusquedaPedidos {
  clienteId: string
  estado?: Estado
  /** yyyy-mm-dd; se envía como inicio de día en UTC. */
  fechaDesde?: string
  /** yyyy-mm-dd; se envía como fin de día en UTC. */
  fechaHasta?: string
  page?: number
  size?: number
}

export function buscarPedidos(b: BusquedaPedidos): Promise<PaginaPedidos> {
  const q = new URLSearchParams({ clienteId: b.clienteId })
  if (b.estado) q.set('estado', b.estado)
  if (b.fechaDesde) q.set('fechaDesde', `${b.fechaDesde}T00:00:00Z`)
  if (b.fechaHasta) q.set('fechaHasta', `${b.fechaHasta}T23:59:59Z`)
  if (b.page !== undefined) q.set('page', String(b.page))
  if (b.size !== undefined) q.set('size', String(b.size))
  return pedir<PaginaPedidos>(`/pedidos?${q.toString()}`, { method: 'GET', headers: cabeceras() })
}

export function obtenerPedido(id: string): Promise<Pedido> {
  return pedir<Pedido>(`/pedidos/${encodeURIComponent(id)}`, {
    method: 'GET',
    headers: cabeceras(),
  })
}

export function crearPedido(pedido: PedidoCreacion, idempotencyKey: string): Promise<Pedido> {
  return pedir<Pedido>(
    '/pedidos',
    {
      method: 'POST',
      headers: cabeceras({ 'idempotency-key': idempotencyKey }),
      body: JSON.stringify(pedido),
    },
    'idempotencia',
  )
}

export function cambiarEstado(id: string, cambio: CambioEstado): Promise<Pedido> {
  return pedir<Pedido>(`/pedidos/${encodeURIComponent(id)}/estado`, {
    method: 'PATCH',
    headers: cabeceras(),
    body: JSON.stringify(cambio),
  })
}

export { API_BASE }
