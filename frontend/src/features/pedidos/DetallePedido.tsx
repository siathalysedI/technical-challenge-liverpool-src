import { useState } from 'react'
import type { Estado } from '../../api/pedidos'
import { mensajeError } from '../../api/mensajes'
import { useCambiarEstado } from '../../hooks/useCambiarEstado'
import { usePedido } from '../../hooks/usePedido'
import { DESTINOS, LABEL_ACCION, transicionesValidas } from '../../lib/estados'

export function DetallePedido({ id }: { id: string }) {
  const pedido = usePedido(id)
  const cambio = useCambiarEstado(id)
  const [aplicado, setAplicado] = useState<Estado | null>(null)

  if (pedido.isPending) return <p role="status">Cargando pedido…</p>
  if (pedido.isError) return <p role="alert">{mensajeError(pedido.error)}</p>

  const actual = pedido.data
  const validas = transicionesValidas(actual.estado)

  function aplicar(destino: Estado) {
    setAplicado(null)
    cambio.mutate(
      { estado: destino, versionEsperada: actual.version },
      { onSuccess: () => setAplicado(destino) },
    )
  }

  return (
    <section>
      <p><a href="#/">← Volver a la lista</a></p>
      <h1>Pedido {actual.id}</h1>
      <dl>
        <dt>Cliente</dt><dd>{actual.clienteId}</dd>
        <dt>Canal</dt><dd>{actual.canal}</dd>
        <dt>Estado</dt><dd>{actual.estado}</dd>
        <dt>Versión</dt><dd>{actual.version}</dd>
        <dt>Total</dt><dd>{actual.total?.toFixed(2) ?? '—'}</dd>
        {actual.tienda && (<><dt>Tienda</dt><dd>{actual.tienda.nombre ?? actual.tienda.id}</dd></>)}
        <dt>Creado</dt><dd>{actual.creadoEn}</dd>
      </dl>

      <table>
        <thead>
          <tr><th>SKU</th><th>Cantidad</th><th>Precio</th></tr>
        </thead>
        <tbody>
          {actual.lineas.map((l, i) => (
            <tr key={`${l.sku}-${i}`}>
              <td>{l.sku}</td>
              <td>{l.cantidad}</td>
              <td>{l.precio.toFixed(2)}</td>
            </tr>
          ))}
        </tbody>
      </table>

      {cambio.isPending && <p role="status">Enviando cambio…</p>}
      {cambio.isError && <p role="alert">{mensajeError(cambio.error)}</p>}
      {aplicado && !cambio.isError && (
        <p role="status">Cambio aplicado: {aplicado}.</p>
      )}

      <div role="group" aria-label="Acciones de estado">
        {DESTINOS.filter((e) => e !== actual.estado).map((destino) => (
          <button
            key={destino}
            disabled={!validas.includes(destino) || cambio.isPending}
            onClick={() => aplicar(destino)}
          >
            {LABEL_ACCION[destino]}
          </button>
        ))}
      </div>
    </section>
  )
}
