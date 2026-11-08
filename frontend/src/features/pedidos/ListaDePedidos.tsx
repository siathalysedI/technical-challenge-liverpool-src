import { useState } from 'react'
import type { BusquedaPedidos, Estado } from '../../api/pedidos'
import { mensajeError } from '../../api/mensajes'
import { usePedidos } from '../../hooks/usePedidos'
import { ESTADOS } from '../../lib/estados'

const TAMANO = 20

export function ListaDePedidos() {
  const [clienteId, setClienteId] = useState('')
  const [estado, setEstado] = useState<Estado | ''>('')
  const [desde, setDesde] = useState('')
  const [hasta, setHasta] = useState('')
  const [busqueda, setBusqueda] = useState<BusquedaPedidos | null>(null)

  const { data, isPending, isError, error } = usePedidos(busqueda)

  function consultar(page: number, size: number) {
    setBusqueda({
      clienteId,
      estado: estado || undefined,
      fechaDesde: desde || undefined,
      fechaHasta: hasta || undefined,
      page,
      size,
    })
  }

  return (
    <section>
      <h1>Pedidos — operación</h1>
      <form onSubmit={(e) => { e.preventDefault(); consultar(0, TAMANO) }}>
        <label>
          Cliente
          <input value={clienteId} onChange={(e) => setClienteId(e.target.value)} required />
        </label>
        <label>
          Estado
          <select
            value={estado}
            onChange={(e) => setEstado(e.target.value as Estado | '')}
          >
            <option value="">Todos</option>
            {ESTADOS.map((e) => (
              <option key={e} value={e}>{e}</option>
            ))}
          </select>
        </label>
        <label>
          Desde
          <input type="date" value={desde} onChange={(e) => setDesde(e.target.value)} />
        </label>
        <label>
          Hasta
          <input type="date" value={hasta} onChange={(e) => setHasta(e.target.value)} />
        </label>
        <button type="submit">Buscar</button>
      </form>

      {!busqueda && <p>Indica el cliente y pulsa Buscar.</p>}
      {busqueda && isPending && <p role="status">Cargando…</p>}
      {busqueda && isError && <p role="alert">{mensajeError(error)}</p>}

      {data && (
        <>
          <table>
            <thead>
              <tr>
                <th>Pedido</th>
                <th>Cliente</th>
                <th>Estado</th>
                <th>Total</th>
                <th>Versión</th>
                <th>Creado</th>
              </tr>
            </thead>
            <tbody>
              {data.content.map((p) => (
                <tr key={p.id}>
                  <td><a href={`#/pedidos/${encodeURIComponent(p.id)}`}>{p.id}</a></td>
                  <td>{p.clienteId}</td>
                  <td>{p.estado}</td>
                  <td>{p.total?.toFixed(2) ?? '—'}</td>
                  <td>{p.version}</td>
                  <td>{p.creadoEn}</td>
                </tr>
              ))}
            </tbody>
          </table>
          <p role="status">
            Página {data.page + 1} de {data.totalPages} · {data.totalElements} pedidos
          </p>
          <button disabled={data.page === 0} onClick={() => consultar(data.page - 1, data.size)}>
            Anterior
          </button>
          <button
            disabled={data.page + 1 >= data.totalPages}
            onClick={() => consultar(data.page + 1, data.size)}
          >
            Siguiente
          </button>
        </>
      )}
    </section>
  )
}
