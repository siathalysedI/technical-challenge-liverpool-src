import { describe, expect, it } from 'vitest'
import type { Estado } from '../api/pedidos'
import { transicionesValidas } from './estados'

const TABLA: ReadonlyArray<readonly [Estado, readonly Estado[]]> = [
  ['CREADO', ['PAGADO', 'CANCELADO']],
  ['PAGADO', ['EN_PREPARACION', 'CANCELADO']],
  ['EN_PREPARACION', ['LISTO_PARA_RECOGER']],
  ['LISTO_PARA_RECOGER', ['ENTREGADO']],
  ['ENTREGADO', []],
  ['CANCELADO', []],
]

describe.each(TABLA)('máquina de estados desde %s', (estado, esperado) => {
  it('autoriza exactamente las transiciones del contrato', () => {
    expect(transicionesValidas(estado)).toEqual(esperado)
  })
})

it('no inventa salidas en los estados terminales', () => {
  expect(transicionesValidas('ENTREGADO')).toHaveLength(0)
  expect(transicionesValidas('CANCELADO')).toHaveLength(0)
})
