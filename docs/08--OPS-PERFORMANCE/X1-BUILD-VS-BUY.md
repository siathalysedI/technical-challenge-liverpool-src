# Decisión: motor de búsqueda de pedidos — construir o comprar

## La pieza concreta

La búsqueda de pedidos del asociado: filtrar por cliente, estado y rango de
fechas con paginación (ítem 14 del examen). Hoy la resuelve MongoDB con
índices selectivos: `{clienteId, creadoEn}` y `{estado, creadoEn}`, consulta
de igualdad + rango desde `PedidoMongoRepository.filtro()`. Sin servicio
externo, sin costo adicional, con p95 medido dentro del SLO de búsqueda.

## Las dos opciones

**Construir (lo que está implementado).** Mongo ya es el almacén del pedido:
la búsqueda es una consulta más sobre índices que ya existen. Si mañana hacen
falta coincidencias parciales o texto libre, el camino propio es `$text` con
índice de texto o expresiones regulares ancladas (`^prefijo`) sobre índices
B-tree — con la limitación conocida: `$regex` sin anclar y texto libre sobre
millones de documentos se cae por escaneo de índice.

**Comprar.** Un buscador administrado: Algolia (índices hospedados, ranking
por relevancia, SDK directo desde el frontend con claves de búsqueda),
Elasticsearch/Elastic Cloud sobre GCP, o Cloud Search. El patrón es el mismo
en los tres: un proceso de sincronización (aquí encajaría el outbox, que ya
emite cada cambio) alimenta el índice externo, y la lectura se desvía del
servicio de pedidos.

## Costo (orden de magnitud, precios públicos a finales de 2025 — confirmar antes de firmar)

| | Construir | Algolia | Elastic Cloud GCP |
|---|---|---|---|
| Fijo mensual | 0 — Mongo está incluido en el despliegue | plan de pago por uso, gratis hasta decenas de miles de búsquedas/mes, después ≈ 0,50 USD / 1.000 operaciones | cluster pequeño desde ≈ 65–115 USD/mes según nodo |
| Marginal por búsqueda | despreciable (índice en RAM del atlas M0 con holgura) | crece lineal con el tráfico | 0 una vez pagado el cluster |
| Costo oculto | ingeniería cuando el patrón de consulta se complica | sincronización + SDK + doble fuente de verdad | igual que Algolia, más operación del cluster |

## Riesgo

- **Construir**: latencia en temporada alta si el patrón de consulta escala
  peor de lo modelado (texto libre, facetas, coincidencias parciales). El
  límite es conocido y se puede medir: consulto el índice, si deja de
  cubrirse con *index scan* y p95 > 300 ms, el problema es de arquitectura de
  buscador, no de Mongo.
- **Comprar**: *vendor lock-in* sobre el punto de contacto más visible del
  asociado (la pantalla de búsqueda), costo creciente con el tráfico, y una
  segunda fuente de verdad que hay que reconciliar. Un cambio de ranking o de
  API del proveedor me convierte un *bug* ajeno en indisponibilidad propia.
## Decisión

**Construir ahora sobre los índices de Mongo.** El requisito actual —filtro
selectivo por cliente/estado/fecha con paginación— es el caso fácil de B-tree,
y el almacén ya está pagado. **Se compra cuando** alguno de estos disparadores
sea real: más de ≈1.000 búsquedas/s sostenidas en el pico con Mongo como
cuello de botella medido; o texto libre, relevancia o facetas que el índice
selectivo ya no cubra. El disparador se decide con la métrica del SLO, no con
la intuición: si p95 de búsqueda se sale del presupuesto de error en un pico
con índice cubriendo la consulta, entonces la conversación con Algolia tiene
datos.

El diseño no bloquea el cambio: `PedidoRepository.buscar()` es un puerto; el
buscador externo entraría como un adaptador de salida más, y el outbox ya
existe como fuente de verdad para la sincronización de índice.
