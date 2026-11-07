# Síntesis del Act-1 — arquitectura en dos páginas

Versión corta de la arquitectura de referencia ([06](./06--WOW-ARQUITECTURA-REFERENCIA.md)) para lectura rápida y para la lámina de entrevista. Todo lo que está aquí sale de los ADR-001, ADR-002 y ADR-003; el detalle vive en ellos.

## Qué se construye y por qué

Un servicio de pedidos que es la fuente de verdad del ciclo de vida del pedido en canales digitales (app y web), con recogida en tienda física operada por la plataforma POS del proveedor. El pedido se crea, se consulta, cambia de estado por reglas y publica eventos que otros sistemas consumen. El problema a resolver no es el CRUD: es mantener el estado consistente con los eventos bajo reintentos de red y de broker, y hacerlo evolucionar por canal sin reescribir el núcleo.

## Componentes y su servicio en GCP

Cada caja nombra el servicio de GCP que la sostiene; la operación se hace con esos servicios, no con una abstracción teórica.

```mermaid
flowchart LR
  A[App y sitio web] --> LB["Balanceo y OIDC — Cloud Load Balancer + Identity Platform"]
  LB --> ORD["Servicio de pedidos — Cloud Run"]
  ORD --> DB[("Pedidos y outbox — MongoDB Atlas M0")]
  DB --> RLY["Relay de outbox — Cloud Run jobs"]
  RLY --> PS["Eventos de pedido — Pub/Sub"]
  PS --> NOT["Notificaciones — Cloud Run"]
  PS --> INV["Vista de inventario — Cloud Run"]
  PS --> ACL["Adaptador anti-corrupción — Cloud Run"]
  ACL --> POS["Caja en tienda — plataforma POS del proveedor"]
  PS -.->|agota reintentos| DLQ["dead-letter pedidos-evento-dlq — Pub/Sub"]
  DLQ -.-> ALERT["Alerta y runbook — Cloud Monitoring"]
  SEC["Secretos — Secret Manager"] -.-> ORD
  SEC -.-> RLY
```

## Flujo 1 — crear pedido

```mermaid
sequenceDiagram
  participant C as App o web
  participant O as Servicio de pedidos
  participant M as MongoDB
  C->>O: POST /pedidos (Idempotency-Key)
  O->>M: transacción: insert pedido + insert evento PedidoCreado en outbox
  M-->>O: confirmación
  O-->>C: 201 Pedido
  Note over O,M: el relay lee la outbox y publica en Pub/Sub después
```

## Flujo 2 — cambio de estado con evento

```mermaid
sequenceDiagram
  participant OP as Operación / app
  participant O as Servicio de pedidos
  participant M as MongoDB
  participant PS as Pub/Sub
  OP->>O: PATCH /pedidos/{id}/estado (estado, versionEsperada)
  O->>M: ¿versión vigente == versionEsperada y transición válida?
  alt versión o transición no coinciden
    O-->>OP: 409 conflicto o 422 transición inválida
  else aceptado
    O->>M: transacción: actualizar estado y version + evento EstadoCambiado en outbox
    O-->>OP: 200 Pedido
    M->>PS: relay publica EstadoCambiado
  end
```

El mismo cambio persistido y su evento se escriben juntos, en una transacción. El consumidor que reciba un duplicado lo ignora por `eventoId`; si recibe un evento de versión menor que la que ya procesó para ese pedido, lo descarta. Con eso, el orden garantizado es el de cada pedido, que es el único orden que el negocio percibe.

## Las tres decisiones

**POS del proveedor versus servicios propios** ([ADR-001](./ADR-001-PLATAFORMA-POS-VS-SERVICIOS-LIVERPOOL.md)). La caja en tienda no se reconstruye: el POS del proveedor es maduro, cumple regulación fiscal y opera el piso. Liverpool es dueño del pedido unificado, su estado y sus eventos. La frontera es un adaptador de anti-corrupción: ni el proveedor ve Mongo ni el dominio ve el modelo del proveedor.

**DDD con hexagonal y eventos** ([ADR-002](./ADR-002-DDD-HEXAGONAL-EVENTOS.md)). El ciclo de vida del pedido es la lógica que más cambia, así que vive en un núcleo de dominio sin Spring ni Mongo, con los puertos hacia REST, persistencia, eventos y secretos. Los adaptadores dependen de los puertos, nunca al revés. Resultado: las reglas de estado se prueban sin arrancar la plataforma y los contratos (OpenAPI/AsyncAPI) se publican antes que el código.

**Outbox, idempotencia y orden** ([ADR-003](./ADR-003-OUTBOX-IDEMPOTENCIA-ORDEN.md)). Pub/Sub entrega al menos una vez y sin orden global, así que se asume el duplicado y se controla. El evento se escribe con el estado en la misma transacción y un relay lo publica al confirmarse el broker. La creación lleva `Idempotency-Key`; los consumidores deduplican por `eventoId` y respetan la `version` del agregado.

## Límites y siguientes pasos

La referencia es para GCP en capa gratuita: MongoDB Atlas M0 (512 MB) y Cloud Run con su cuota, dimensionados para la corrida de evaluación y para una carga corta de k6, no para la temporada alta real. El escalado, la réplica multi-región y el sharding se justifican con mediciones, no por anticipado. Los detalles de persistencia están en [08](./08--MODELO-MONGO.md) y la seguridad del borde en [09](./09--SEGURIDAD-API.md).

> **Para la lámina de entrevista:** exportar este archivo a diagrama editable. El bloque `mermaid` de Componentes se pega tal cual en draw.io (Extras → Insert → Mermaid) o en Lucidchart (Insert → Mermaid), y desde ahí se ordena en una sola lámina con los dos flujos al lado. No se dibuja de nuevo: se reutiliza este mismo grafo para que el diagrama de la entrevista y la referencia del repo no diverjan.
