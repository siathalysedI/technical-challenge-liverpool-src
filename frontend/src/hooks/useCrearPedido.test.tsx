import { renderHook, waitFor } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import type { PedidoCreacion } from '../api/pedidos'
import { ApiError } from '../api/client'
import { mensajeError } from '../api/mensajes'
import { envolverQuery, respuesta } from '../test/utils'
import { PEDIDO_BASE, problema } from '../test/fijos'
import { useCrearPedido } from './useCrearPedido'

const PEDIDO_NUEVO: PedidoCreacion = {
  clienteId: 'c-104820',
  canal: 'APP',
  lineas: [{ sku: '1801234567890', cantidad: 1, precio: 1299 }],
}
const CONFLICTO_IDEMPOTENCIA = problema(
  409,
  'https://api.liverpool-pedidos.example/errors/idempotencia',
  'La Idempotency-Key ya se usó con un cuerpo distinto',
)
const CONFLICTO_VERSION = problema(
  409,
  'https://api.liverpool-pedidos.example/errors/conflicto-version',
  'Conflicto de versión',
)

describe('useCrearPedido', () => {
  it('el 409 de creación se reporta como conflicto de idempotencia, distinto del de versión', async () => {
    const fetchMock = vi.fn(async () => respuesta(409, CONFLICTO_IDEMPOTENCIA))
    vi.stubGlobal('fetch', fetchMock)

    const { result } = renderHook(() => useCrearPedido(), { wrapper: envolverQuery })
    result.current.mutate({ pedido: PEDIDO_NUEVO, idempotencyKey: crypto.randomUUID() })

    await waitFor(() => expect(result.current.isError).toBe(true))
    const error = result.current.error
    expect(error).toBeInstanceOf(ApiError)
    expect((error as ApiError).conflicto).toBe('idempotencia')
    expect(mensajeError(error)).toContain('Idempotency-Key')
    expect(mensajeError(error)).not.toBe(mensajeError(new ApiError(409, CONFLICTO_VERSION, 'version')))
    expect(mensajeError(new ApiError(409, CONFLICTO_VERSION, 'version'))).toBe(
      'El pedido cambió, recargando.',
    )
  })

  it('la misma intención reenvía la misma Idempotency-Key en el reintento', async () => {
    const fetchMock = vi.fn(async (_url: string, _init?: RequestInit) => respuesta(201, { ...PEDIDO_BASE }))
    vi.stubGlobal('fetch', fetchMock)

    const clave = crypto.randomUUID()
    const { result } = renderHook(() => useCrearPedido(), { wrapper: envolverQuery })
    result.current.mutate({ pedido: PEDIDO_NUEVO, idempotencyKey: clave })
    await waitFor(() => expect(result.current.isSuccess).toBe(true))

    // reintento de la misma intención (el formulario conserva la clave)
    result.current.mutate({ pedido: PEDIDO_NUEVO, idempotencyKey: clave })
    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(2))

    const cabecerasDe = (i: number) =>
      ((fetchMock.mock.calls[i]?.[1] as RequestInit).headers as Record<string, string>)[
        'idempotency-key'
      ]
    expect(cabecerasDe(0)).toBe(clave)
    expect(cabecerasDe(1)).toBe(clave)
  })
})
