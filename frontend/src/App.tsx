import { useEffect, useState } from 'react'
import { DetallePedido } from './features/pedidos/DetallePedido'
import { ListaDePedidos } from './features/pedidos/ListaDePedidos'

const PREFIJO = '#/pedidos/'

/** Navegación mínima por hash: la lista enlaza a #/pedidos/&lt;id&gt; sin traer un router. */
export function App() {
  const [hash, setHash] = useState(window.location.hash)

  useEffect(() => {
    const alCambiar = () => setHash(window.location.hash)
    window.addEventListener('hashchange', alCambiar)
    return () => window.removeEventListener('hashchange', alCambiar)
  }, [])

  if (hash.startsWith(PREFIJO)) {
    const id = decodeURIComponent(hash.slice(PREFIJO.length))
    if (id) return <DetallePedido id={id} />
  }
  return <ListaDePedidos />
}
