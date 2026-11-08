import type { components } from '../api/schema'
import type { Pedido } from '../api/pedidos'

export type Problema = components['schemas']['Problema']

export const PEDIDO_BASE: Pedido = {
  id: 'p-20261107-0001',
  clienteId: 'c-104820',
  canal: 'APP',
  estado: 'CREADO',
  lineas: [{ sku: '1801234567890', cantidad: 1, precio: 1299 }],
  total: 1299,
  version: 1,
  creadoEn: '2026-11-07T18:42:10Z',
}

export function problema(
  status: number,
  type: string,
  title: string,
  detail?: string,
): Problema {
  return { type, title, status, detail }
}
