import { fireEvent, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { BusquedaPedidos, PaginaPedidos } from '../../api/pedidos'
import { ApiError } from '../../api/client'
import { PEDIDO_BASE, problema } from '../../test/fijos'
import { ListaDePedidos } from './ListaDePedidos'

const usePedidosMock = vi.hoisted(() => vi.fn())

vi.mock('../../hooks/usePedidos', () => ({ usePedidos: usePedidosMock }))

interface ResultadoPedidos {
  data?: PaginaPedidos
  isPending: boolean
  isError: boolean
  error?: unknown
}

const SIN_CONSULTA = { data: undefined, isPending: true, isError: false, error: null }

function pagina(page: number, totalPages = 3): PaginaPedidos {
  return {
    content: [
      { ...PEDIDO_BASE, version: page + 1 },
      {
        ...PEDIDO_BASE,
        id: `p-20261107-000${page + 2}`,
        clienteId: 'c-207311',
        estado: 'PAGADO',
        total: undefined,
      },
    ],
    page,
    size: 20,
    totalElements: 42,
    totalPages,
  }
}

/** Sin consulta el hook real devuelve data undefined; el mock respeta eso. */
function simular(resultado: ResultadoPedidos) {
  usePedidosMock.mockImplementation((busqueda: BusquedaPedidos | null) =>
    busqueda === null ? SIN_CONSULTA : resultado,
  )
}

function ultimaBusqueda(): BusquedaPedidos | null | undefined {
  return usePedidosMock.mock.lastCall?.[0] as BusquedaPedidos | null | undefined
}

async function consultar(cliente = 'c-104820') {
  const user = userEvent.setup()
  await user.type(screen.getByLabelText('Cliente'), cliente)
  await user.click(screen.getByRole('button', { name: 'Buscar' }))
}

beforeEach(() => {
  usePedidosMock.mockReset()
  simular({ isPending: true, isError: false })
  window.history.replaceState(null, '', '/')
})

describe('ListaDePedidos', () => {
  it('pide el cliente antes de consultar y muestra la carga al buscar', async () => {
    render(<ListaDePedidos />)
    expect(screen.getByText('Indica el cliente y pulsa Buscar.')).toBeTruthy()

    await consultar()

    expect(screen.getByRole('status').textContent).toBe('Cargando…')
    expect(ultimaBusqueda()).toEqual({
      clienteId: 'c-104820',
      estado: undefined,
      fechaDesde: undefined,
      fechaHasta: undefined,
      page: 0,
      size: 20,
    })
  })

  it('lista los pedidos de la página con sus columnas y totales', async () => {
    simular({ data: pagina(0), isPending: false, isError: false })
    render(<ListaDePedidos />)
    await consultar()

    const filas = screen.getAllByRole('row').slice(1)
    expect(filas).toHaveLength(2)

    const primera = within(filas[0]!)
    expect(primera.getByRole('link', { name: PEDIDO_BASE.id })).toBeTruthy()
    expect(primera.getByText('c-104820')).toBeTruthy()
    expect(primera.getByText('CREADO')).toBeTruthy()
    expect(primera.getByText('1299.00')).toBeTruthy()
    // total ausente en el contrato se muestra como guion, no como NaN
    expect(within(filas[1]!).getByText('—')).toBeTruthy()

    expect(screen.getByText('Página 1 de 3 · 42 pedidos')).toBeTruthy()
  })

  it('los filtros alimentan la clave de consulta', async () => {
    simular({ data: pagina(0), isPending: false, isError: false })
    render(<ListaDePedidos />)

    const user = userEvent.setup()
    await user.type(screen.getByLabelText('Cliente'), 'c-104820')
    await user.selectOptions(screen.getByLabelText('Estado'), 'PAGADO')
    fireEvent.change(screen.getByLabelText('Desde'), { target: { value: '2026-11-01' } })
    fireEvent.change(screen.getByLabelText('Hasta'), { target: { value: '2026-11-07' } })
    await user.click(screen.getByRole('button', { name: 'Buscar' }))

    expect(ultimaBusqueda()).toEqual({
      clienteId: 'c-104820',
      estado: 'PAGADO',
      fechaDesde: '2026-11-01',
      fechaHasta: '2026-11-07',
      page: 0,
      size: 20,
    })
  })

  it('pagina hacia delante y hacia atrás conservando tamaño y filtros', async () => {
    simular({ data: pagina(0), isPending: false, isError: false })
    render(<ListaDePedidos />)
    await consultar()

    const anterior = screen.getByRole<HTMLButtonElement>('button', { name: 'Anterior' })
    expect(anterior.disabled).toBe(true)

    simular({ data: pagina(1), isPending: false, isError: false })
    const user = userEvent.setup()
    await user.click(screen.getByRole('button', { name: 'Siguiente' }))

    expect(ultimaBusqueda()).toMatchObject({ page: 1, size: 20, clienteId: 'c-104820' })
    expect(screen.getByText('Página 2 de 3 · 42 pedidos')).toBeTruthy()

    simular({ data: pagina(0), isPending: false, isError: false })
    await user.click(screen.getByRole('button', { name: 'Anterior' }))
    expect(ultimaBusqueda()).toMatchObject({ page: 0, size: 20 })

    simular({ data: pagina(1), isPending: false, isError: false })
    await user.click(screen.getByRole('button', { name: 'Siguiente' }))
    simular({ data: pagina(2), isPending: false, isError: false })
    await user.click(screen.getByRole('button', { name: 'Siguiente' }))
    expect(ultimaBusqueda()).toMatchObject({ page: 2, size: 20 })
    const siguiente = screen.getByRole<HTMLButtonElement>('button', { name: 'Siguiente' })
    expect(siguiente.disabled).toBe(true)
  })

  it('al pulsar un pedido navega al detalle por hash', async () => {
    simular({ data: pagina(0), isPending: false, isError: false })
    render(<ListaDePedidos />)
    await consultar()

    const enlace = screen.getByRole('link', { name: PEDIDO_BASE.id })
    expect(enlace.getAttribute('href')).toBe(`#/pedidos/${PEDIDO_BASE.id}`)

    const user = userEvent.setup()
    await user.click(enlace)
    expect(window.location.hash).toBe(`#/pedidos/${PEDIDO_BASE.id}`)
  })

  it('muestra el error del contrato en una alerta', async () => {
    simular({
      isPending: false,
      isError: true,
      error: new ApiError(403, problema(403, 'about:blank', 'Sin permiso')),
    })
    render(<ListaDePedidos />)
    await consultar()

    expect(screen.getByRole('alert').textContent).toBe('Sin permiso (403)')
    expect(screen.queryByRole('table')).toBeNull()
  })

  it('sin resultados muestra la tabla vacía y el conteo en cero', async () => {
    simular({
      data: { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 },
      isPending: false,
      isError: false,
    })
    render(<ListaDePedidos />)
    await consultar()

    expect(screen.getAllByRole('row')).toHaveLength(1) // solo la cabecera
    expect(screen.getByText('Página 1 de 0 · 0 pedidos')).toBeTruthy()
    expect(screen.getByRole<HTMLButtonElement>('button', { name: 'Siguiente' }).disabled).toBe(true)
  })
})
