import { screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import type { Estado, Pedido } from '../../api/pedidos'
import { DetallePedido } from './DetallePedido'
import { renderConQuery, respuesta } from '../../test/utils'
import { PEDIDO_BASE } from '../../test/fijos'
import { DESTINOS, ESTADOS, LABEL_ACCION, transicionesValidas } from '../../lib/estados'

async function montar(estado: Estado) {
  const pedido: Pedido = { ...PEDIDO_BASE, estado }
  vi.stubGlobal('fetch', vi.fn(async () => respuesta(200, pedido)))
  renderConQuery(<DetallePedido id="p-20261107-0001" />)
  await screen.findByRole('heading', { level: 1 })
}

describe.each(ESTADOS)('DetallePedido en %s', (estado) => {
  it('habilita solo las transiciones válidas y omite el estado actual', async () => {
    await montar(estado)
    const validas = transicionesValidas(estado)

    // el estado vigente no es acción: no tiene botón
    expect(screen.queryByRole('button', { name: LABEL_ACCION[estado] })).toBeNull()

    for (const destino of DESTINOS) {
      const boton = screen.queryByRole<HTMLButtonElement>('button', { name: LABEL_ACCION[destino] })
      if (destino === estado) continue
      expect(boton, `botón ${destino}`).not.toBeNull()
      expect(boton!.disabled, `habilitado: ${destino}`).toBe(!validas.includes(destino))
    }
  })
})
