# Arquitectura de referencia: comercio unificado event-driven

Referencia de máximo nivel que siguen los equipos de Backend, Full Stack y DevOps. Es la vista de producción en GCP, no el borrador local: mismos componentes, mismos contratos, mismos gates.

## Componentes y servicios de GCP

- Canales: app (React/TypeScript con Vite) y sitio web; frontend de operación para tiendas, con los mismos tipos alineados al OpenAPI del servicio.
- API gateway de acceso: Cloud Load Balancer con autenticación OAuth2/OIDC en el borde; Identity Platform o el proveedor de identidad de Liverpool emiten los tokens.
- Servicio de pedidos en Cloud Run: hexagonal con DDD; puertos REST, persistencia y publicación; versión optimista en cambios de estado (409) e Idempotency-Key en la creación.
- MongoDB Atlas (M0 en el ambiente de evaluación): colección de pedidos y colección de outbox en la misma transacción; índices para búsqueda por cliente, estado y rango de fechas; shard key propuesto para temporada alta: cliente como unidad natural de acceso (los pedidos de un mismo cliente conviven en el mismo shard y las búsquedas habituales quedan acotadas).
- Relay de outbox: job en Cloud Run que lee la outbox, publica en Pub/Sub y marca publicado tras la confirmación del broker; métrica de retraso alertada.
- Pub/Sub: temas de pedido (`pedidos.creado`, `pedidos.estado-cambiado`), suscripciones por consumidor y dead-letter topic `pedidos-evento-dlq` con política declarada en Terraform.
- Consumidores: notificaciones, vista de inventario para tiendas y sincronización hacia el POS del proveedor a través del adaptador de anti-corrupción; todos idempotentes por identificador de evento y por versión del agregado para preservar el orden por pedido.
- Secret Manager para credenciales y cadenas de conexión; Artifact Registry para las imágenes; service accounts con permiso mínimo.
- Observabilidad: Cloud Logging con logs estructurados y correlación por id de pedido; OpenTelemetry con trazas que cruzan desde la petición REST hasta la publicación del evento y el consumo; Cloud Monitoring con SLOs de latencia y throughput y alertas con runbook.
- Terraform para todo el aprovisionamiento; pipeline en GitHub Actions con quality gate de cobertura sobre el dominio que detiene el despliegue si falla; liberación con revisiones de Cloud Run y división de tráfico.

```mermaid
flowchart LR
  subgraph canales [Canales]
    A[App React]
    W[Site web]
    OP[Frontend de operacion]
  end
  A --> LB["Cloud Load Balancer + OIDC"]
  W --> LB
  OP --> LB
  LB --> ORD[Servicio de pedidos Cloud Run - hexagonal]
  ORD --> ATX[("MongoDB Atlas: pedidos y outbox")]
  ATX --> RLY[Relay de outbox Cloud Run]
  RLY --> PS[Pub/Sub temas de pedido]
  PS --> N[Notificaciones]
  PS --> V[Vista de inventario tiendas]
  PS --> ACL[Adaptador anti-corrupcion]
  ACL --> POS[Plataforma POS del proveedor]
  PS -->|excede reintentos| DLQ[Dead-letter topic]
  DLQ --> ALERT["Cloud Monitoring y runbook"]
  ORD -.-> SM[Secret Manager]
  RLY -.-> SM
  ORD & RLY & N & V & ACL --> OTEL[OTel trazas cruzadas]
  OTEL --> TRACE["Cloud Trace y Logging"]
```

## Egreso hacia la base de datos

El servicio de pedidos no sale a internet por el pool compartido de Cloud Run: su
tráfico va por una VPC propia, una subred dedicada y un Cloud NAT con IP externa
reservada (`34.123.223.126`). Así MongoDB Atlas allowlistea un solo `/32` en vez
de abrir `0.0.0.0/0`. La cadena completa, su coste y su verificación están en
[15--INFRA-EGRESS.md](./15--INFRA-EGRESS.md).

## Decisiones que sostienen la referencia

- Multicanal, un solo modelo: app, web y operación comparten los contratos OpenAPI y AsyncAPI publicados antes que el código; un canal nuevo es un adaptador, no una bifurcación del servicio.
- Consistencia asincrónica con garantía transaccional: la outbox liga el estado persistido con su evento; el relay publica con reintentos; los consumidores deduplican y respetan la versión del agregado, de modo que el orden percibido es el de cada pedido.
- Frontera con el proveedor protegida: el POS nunca ve el modelo interno ni al revés; timeouts, reintentos y DLQ contienen el ruido del mundo externo.
- Operación primero: SLOs, alertas con runbook y trazas que cruzan la publicación del evento; una corrida del pipeline detenida por el quality gate se celebra como evidencia de que el gate funciona.
- Evolución: revisión de Cloud Run con división de tráfico para canary; el siguiente paso planificado es la replicación multi-región cuando el catálogo y los pedidos de temporada alta lo pidan, con una estrategia de escritura en la región primaria y lectura de proximidad, y solo después de medir el costo frente al beneficio esperado; la separación dev/prod ya está en Terraform con el mismo módulo.

La referencia se demuestra en vivo: el servicio de pedidos desplegado en GCP y operando es la prueba de que el resto de los equipos puede seguirla sin inventar una segunda verdad.
