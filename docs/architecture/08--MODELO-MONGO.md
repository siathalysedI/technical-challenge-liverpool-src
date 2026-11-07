# Modelo de datos en MongoDB — colección pedidos y outbox

Documento de diseño del persistido. Coherente con la referencia ([06](./06--WOW-ARQUITECTURA-REFERENCIA.md)), la shard key anotada en el maestro y ADR-002/ADR-003. El ambiente de evaluación es MongoDB Atlas M0; el modelo está escrito para ese límite y para el salto posterior sin reescribir.

## Colección `pedidos`

Un documento por pedido. Las líneas van **embebidas**.

```json
{
  "_id": "p-20261107-0001",
  "clienteId": "c-104820",
  "canal": "APP",
  "estado": "CREADO",
  "tiendaId": "t-0231",
  "lineas": [
    { "sku": "1801234567890", "cantidad": 1, "precio": 1299.00 },
    { "sku": "1809876543210", "cantidad": 2, "precio": 499.50 }
  ],
  "total": 2298.00,
  "version": 1,
  "creadoEn": "2026-11-07T18:42:10Z",
  "actualizadoEn": "2026-11-07T18:42:10Z"
}
```

### Por qué las líneas van embebidas

- **Se leen y se escriben juntas.** El caso de uso dominante abre un pedido y muestra todas sus líneas; no existe la operación "léeme solo la línea 3 sin el pedido". Embeber evita un `$lookup` o una segunda consulta por cada detalle.
- **Son un valor intrínseco del agregado.** Un pedido no es válido sin sus líneas; su ciclo de vida es el del pedido. Al embeberlas, la unidad de consistencia (el documento) coincide con la unidad del dominio (el agregado `Pedido`), y la actualización optimista por `version` es una sola escritura atómica.
- **Crecimiento acotado.** El número de líneas por pedido es pequeño y realista en retail; el documento no se acerca al límite de 16 MB. Un catálogo con miles de unidades por pedido sería otro caso, y no es este.

### Por qué catálogo y tienda NO van embebidos

- **`sku` referencia el catálogo de producto.** Nombre, categoría o precio vigente del catálogo cambian por su propio ciclo (una campaña renombra un producto, una promoción ajusta precio). Embeber todo el producto copiaría un maestro en cada pedido y obligaría a reescribir pedidos históricos ante un cambio de catálogo. Se guarda el `sku` y el `precio` **de momento**: el precio pagado queda congelado en la línea como historia, y el maestro se lee por referencia cuando hace falta.
- **`tiendaId` referencia el maestro de tiendas.** Es otro contexto bounded, lo alimenta otro equipo y se edita desde operación. Embeber dirección o nombre de tienda desincronizaría cientos de pedidos cuando la tienda cambia de horario o de nombre. El pedido apunta por id; la tienda se resuelve en el adaptador o en la vista de operación.

Regla práctica: **se embebe lo que el pedido posee y cambia con él; se referencia lo que le pertenece a otro contexto y cambia por su cuenta.**

## Índices

Diseñados contra las búsquedas del contrato (GET /pedidos por cliente y rango de fechas; filtros por estado) y la operación de tienda. Se crean en el arranque de aplicación y son los mismos en local (Docker) y en Atlas.

```js
// Búsqueda habitual del cliente: sus pedidos, más recientes primero. Cubre el eje
// clienteId + rango de creadoEn y sirve como camino de orden natural.
db.pedidos.createIndex({ clienteId: 1, creadoEn: -1 }, { name: "idx_cliente_fecha" })

// Pantallas de operación por estado dentro de un rango (cola de preparación, etc.).
db.pedidos.createIndex({ estado: 1, creadoEn: -1 }, { name: "idx_estado_fecha" })

// Consulta de tienda en piso: qué tiene cada tienda por estado.
db.pedidos.createIndex({ tiendaId: 1, estado: 1 }, { name: "idx_tienda_estado" })

// Búsqueda por producto dentro del documento embebido; índice secundario sobre el array.
db.pedidos.createIndex({ "lineas.sku": 1 }, { name: "idx_lineas_sku" })
```

El índice de `lineas.sku` habilita la búsqueda por producto sin desnormalizar una tabla aparte; es un índice multikey sobre el arreglo embebido y se usa solo para "encontrar pedidos que llevan este SKU", no para el flujo transaccional por cliente.

## Shard key: `{ clienteId, creadoEn }`

Para temporada alta (Buen Fin, Hot Sale) se propone una colección shardada. La clave es **compuesta** `{ clienteId: 1, creadoEn: 1 }`:

- **El cliente es la unidad natural de acceso.** La búsqueda dominante es "los pedidos de un cliente"; con `clienteId` en la clave, todos los pedidos de un mismo cliente caen en el mismo shard y la consulta se resuelve en un solo fragmento (targeted query, no scatter-gather).
- **`creadoEn` habilita el rango y limita el tamaño de chunk.** La clave de shard debe repartir la escritura en el tiempo; incluir la fecha de creación evita el hotspot de un solo shard que recibe todo lo del cliente y acota el conjunto por temporada. Las consultas por cliente + rango de fechas quedan dirigidas al shard y al rango correctos.
- **Coherencia con el contrato.** `clienteId` es parámetro requerido de GET /pedidos, así que el acceso normal ya trae el prefijo de la clave de shard.

Es una decisión de diseño documentada; el `shardKey` se habilita en el módulo de infraestructura cuando se mida volumen real, no antes (ver [06](./06--WOW-ARQUITECTURA-REFERENCIA.md) y fila 37 del maestro).

## Campo `version` — concurrencia optimista

Cada actualización de estado usa `version` como token de concurrencia (ADR-003). La escritura es una operación condicionada:

```js
db.pedidos.updateOne(
  { _id: "p-20261107-0001", version: 2 },              // versionEsperada
  { $set: { estado: "EN_PREPARACION", actualizadoEn: ISODate("...") },
    $inc: { version: 1 } }
)
// matchedCount == 0  =>  otra operación avanzó la versión  =>  responder 409
```

Si el documento ya no está en la `versionEsperada`, no se aplica y el servicio devuelve 409; el cliente releé la versión vigente y decide. No hay bloqueos: la consistencia la pone la comparación de versión dentro de la transacción que también escribe el evento.

## Colección `pedidos_outbox`

Patrón outbox: el evento se escribe aquí dentro de la misma transacción que cambia el pedido, y el relay lo publica y marca. Garantiza "ningún cambio sin evento y ningún evento de un cambio que no se guardó" (ADR-003).

```json
{
  "_id": "ob-0001",
  "eventoId": "e-3f1a-9c22",
  "tipoEvento": "EstadoCambiado",
  "pedidoId": "p-20261107-0001",
  "aggregateVersion": 3,
  "payload": { "...": "mensajeAsyncAPI completo, listo para publicar" },
  "creadoEn": "2026-11-07T20:05:40Z",
  "procesadoAt": null,
  "intentoPublicacion": 0
}
```

```js
// El relay toma pendientes ordenados y marca al publicar. Índice para el filtro
// procesadoAt == null sin.collection-scan costoso.
db.pedidos_outbox.createIndex({ procesadoAt: 1, creadoEn: 1 },
  { partialFilterExpression: { procesadoAt: null }, name: "idx_outbox_pendiente" })
```

- `procesadoAt` nulo = pendiente; se llena con la marca de tiempo cuando el broker confirma. El relay solo toca los nulos.
- `intentoPublicacion` acota los reintentos del relay; un registro que no publica tras N intentos se deja a la vista con alerta, sin borrarlo.

### Retención y limpieza

La outbox es una cola temporal, no un archivo histórico: los eventos ya viven en Pub/Sub y en el historial del pedido. Se retienen **alrededor de 24 horas** de registros ya publicados y se limpian en el mismo ciclo del relay, condicionado a `procesadoAt != null` y `creadoEn` fuera de la ventana. La limpieza borra documentos **publicados y antiguos**, nunca pendientes (ADR-003, mitigación). No se fija un umbral absoluto en el diseño: se dimensiona por el volumen observado.

## TTL y capacidad en capa gratuita

- El M0 de Atlas tiene un límite duro de almacenamiento (512 MB) y no es de producción. El modelo cabe holgado en la corrida de evaluación porque la outbox se limpia y los `pedidos` de prueba son pocos.
- No se inventan cifras de capacidad de pedidos por mes: **se miden**. La carga corta de k6 (ítems de performance) y el conteo real de documentos fijan la proyección antes de tocar cualquier ajuste. Los índices anteriores tienen un costo de almacenamiento acotado pero no nulo; se revisa en M0 con datos reales de la corrida.
- Un TTL nativo sobre `pedidos_outbox.procesadoAt` sería una opción de limpieza, pero se **prefiere la limpieza explícita del relay** condicionada a `publicado`: el TTL de Mongo expira por fecha de indexado y podría borrar un pendiente cuyo `creadoEn` sea viejo; la condición de publicado es más segura. Queda como mejora a evaluar, no se asume.
