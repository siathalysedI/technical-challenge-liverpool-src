import { renderConQuery, respuesta } from '../test/utils'
import { PEDIDO_BASE, problema } from '../test/fijos'
import { ApiError } from '../api/client'
import { useCambiarEstado } from './useCambiarEstado'
import { usePedido } from './usePedido'
import { mensajeError } from '../api/mensajes'
import userEvent from '@testing-library/user-event'
import { screen, waitFor, act } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'

const CONFLICTO_VERSION = problema(
  409,
  'https://api.liverpool-pedidos.example/errors/conflicto-version',
  'Conflicto de versión',
)
const TRANSICION_INVALIDA = problema(
  422,
  'https://api.liverpool-pedidos.example/errors/estado-invalido',
  'Transición de estado no autorizada',
  'No se puede pasar de CREADO a EN_PREPARACION.',
)

function Host({ id }: { id: string }) {
  const pedido = usePedido(id)
  const cambio = useCambiarEstado(id)
  return (
    <div>
      <span data-testid="version">{pedido.data?.version ?? '—'}</span>
      <span data-testid="conflicto">
        {cambio.error instanceof ApiError ? (cambio.error.conflicto ?? '') : ''}
      </span>
      <span data-testid="mensaje">{cambio.isError ? mensajeError(cambio.error) : ''}</span>
      <button disabled={cambio.isPending} onClick={() => cambio.mutate({ estado: 'PAGADO', versionEsperada: 1 })}>
        PAGAR
      </button>
    </div>
  )
}

function mockGet(pedido: typeof PEDIDO_BASE) {
  let gets = 0
  return {
    gets: () => gets,
    fetch: vi.fn(async (_url: string, init?: RequestInit) => {
      if (init?.method === 'PATCH') return undefined // lo pone cada prueba
      gets += 1
      return respuesta(200, { ...pedido, version: gets })
    }),
  }
}

describe('useCambiarEstado', () => {
  it('ante 409 de versión invalida la consulta y recarga la versión vigente', async () => {
    const base = mockGet(PEDIDO_BASE)
    const fetchMock = vi.fn(async (url: string, init?: RequestInit) => {
      if (init?.method === 'PATCH') return respuesta(409, CONFLICTO_VERSION)
      return base.fetch(url, init)
    })
    vi.stubGlobal('fetch', fetchMock)

    renderConQuery(<Host id="p-1" />)
    await screen.findByText('1')
    expect(screen.getByTestId('version').textContent).toBe('1')

    await userEvent.setup().click(screen.getByRole('button', { name: 'PAGAR' }))

    await waitFor(() => expect(screen.getByTestId('conflicto').textContent).toBe('version'))
    // tras la invalidación el pedido se recarga: llega la versión vigente (segundo GET)
    await screen.findByText('2')
    expect(base.gets()).toBe(2)
    expect(screen.getByTestId('mensaje').textContent).toBe('El pedido cambió, recargando.')
  })

  it('mientras la petición está pendiente el botón queda deshabilitado: doble clic = una sola solicitud', async () => {
    let resolver: (r: Response) => void = () => {}
    const pendiente = new Promise<Response>((res) => {
      resolver = res
    })
    const fetchMock = vi.fn(async (_url: string, init?: RequestInit) => {
      if (init?.method === 'PATCH') return pendiente
      return respuesta(200, PEDIDO_BASE)
    })
    vi.stubGlobal('fetch', fetchMock)

    renderConQuery(<Host id="p-1" />)
    await screen.findByText('1')

    const boton = screen.getByRole<HTMLButtonElement>('button', { name: 'PAGAR' })
    await userEvent.setup().dblClick(boton)

    const patches = fetchMock.mock.calls.filter(([, init]) => init?.method === 'PATCH')
    expect(patches.length).toBe(1)
    expect(boton.disabled).toBe(true)

    // se resuelve para no dejar la promesa colgada
    await act(async () => {
      resolver(respuesta(200, { ...PEDIDO_BASE, estado: 'PAGADO', version: 2 }))
    })
  })

  it('ante 422 muestra la transición no permitida y no recarga el pedido', async () => {
    const base = mockGet(PEDIDO_BASE)
    const fetchMock = vi.fn(async (url: string, init?: RequestInit) => {
      if (init?.method === 'PATCH') return respuesta(422, TRANSICION_INVALIDA)
      return base.fetch(url, init)
    })
    vi.stubGlobal('fetch', fetchMock)

    renderConQuery(<Host id="p-1" />)
    await screen.findByText('1')

    await userEvent.setup().click(screen.getByRole('button', { name: 'PAGAR' }))

    await waitFor(() =>
      expect(screen.getByTestId('mensaje').textContent).toContain('Transición no permitida'),
    )
    expect(base.gets()).toBe(1) // ningún GET de más: el 422 no dispara recarga
    expect(screen.getByTestId('conflicto').textContent).toBe('')
  })
})
