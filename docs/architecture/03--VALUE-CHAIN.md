# Value chain: Liverpool comercio unificado

Cadena de valor al estilo Porter adaptada al retailer mexicano, centrada en el flujo de pedidos en línea que terminan en tienda (BOPIS: comprar en línea, recoger en tienda).

## Actividades primarias

| Actividad | Alcance en comercio unificado | Enfoque de la plataforma | Enlace BOPIS |
|---|---|---|---|
| Inbound (abasto y catálogo) | Catálogo, inventario por tienda, precios y promociones vigentes. | Lectura de catálogo con precios consistentes entre canal. | El inventario de tienda disponible es el insumo que habilita la promesa de recogida. |
| Operaciones (el pedido) | Ciclo de vida del pedido: crear, pagar, preparar, listar para recoger, entregar o cancelar. | Servicio de pedidos como fuente de verdad; transiciones válidas y rechazo de las inválidas; eventos en cada cambio. | Al pagar con tienda de recogida, el pedido entra al flujo de preparación de la tienda. |
| Outbound (distribución y recogida) | Entrega a domicilio y surtido en tienda para recogida. | Estado "Listo para recoger" y notificación; integración hacia la plataforma POS del proveedor para cobro o retiro en tienda. | El momento crítico: la tienda surte, ubica y entrega; la plataforma le da visibilidad en tiempo real. |
| Marketing y comercial | Campañas (Buen Fin, Hot Sale), promociones por canal, recomendaciones. | Atribución del canal de origen en el pedido; capacidad de soportar picos de tráfico sin degradar la operación. | Las promociones que impulsan BOPIS suben el volumen en tienda; el sistema debe tolerarlo en temporada alta. |
| Servicio y postventa | Devoluciones, cancelaciones, soporte al cliente y al asociado de tienda. | Cancelación permitida desde Creado o Pagado; trazabilidad completa del historial de estados. | La devolución o el problema en recogida se resuelve con el historial del pedido a la mano. |

## Actividades de soporte

| Actividad | Papel en la plataforma |
|---|---|
| Infraestructura tecnológica | GCP: Cloud Run, Pub/Sub, MongoDB Atlas, Secret Manager; IaC con Terraform; pipeline CI/CD con quality gates. |
| Gestión del talento | Equipos de Backend, Full Stack y DevOps alineados con una arquitectura de referencia común y pruebas que sirven de estándar. |
| Desarrollo tecnológico | Contratos primero (OpenAPI, AsyncAPI), hexagonal con DDD, outbox e idempotencia, observabilidad con SLOs. |
| Compras | Selección de la plataforma POS del proveedor y de servicios administrados en la nube; decisiones build versus buy documentadas. |

## Flujo BOPIS de extremo a extremo

```mermaid
flowchart LR
  A["Cliente: descubre en app o web"] --> B["Selecciona producto con inventario de tienda"]
  B --> C["Checkout con tienda de recogida"]
  C --> D["Pedido creado y evento PedidoCreado"]
  D --> E["Pago: estado Pagado"]
  E --> F["Tienda surte: En preparacion"]
  F --> G["Listo para recoger + notificacion"]
  G --> H["Recoleccion en mostrador o modulo POS"]
  H --> I["Entregado: evento final"]
  E -.-> J["Cancelado desde Pagado o Creado"]
  D -.-> J
```

El margen en BOPIS se gana en dos frentes: el cliente hace el transporte y bajamos el costo de la última milla, y el inventario de la tienda gira más rápido porque vende también lo que no estaba en su piso de venta. Así, la plataforma sirve a los equipos de Backend, Full Stack y DevOps como referencia técnica y, a la vez, hace tangible la promesa comercial de Liverpool: lo tienes hoy, en tu tienda.
