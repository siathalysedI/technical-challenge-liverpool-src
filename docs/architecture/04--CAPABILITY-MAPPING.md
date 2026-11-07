# Capability map: sistema de pedidos unificado

Tres niveles: L1 dominio de negocio, L2 capacidad, L3 actividad operativa. El nivel L1 es el dominio mayor que la plataforma habilita; L2 agrupa capacidades de negocio; L3 es lo observable en el software.

## Nivel L1

- **Comercio Unificado:** gestión integral de pedidos y compras entre canales digitales y tiendas físicas.

## Nivel L2

1. **Gestión de pedidos:** ciclo de vida completo del pedido, fuente de verdad de su estado.
2. **Gestión de catálogo y precios:** exposición de productos, precios y disponibilidad por tienda.
3. **Pagos y cobro:** autorización en línea y cobro en tienda vía POS del proveedor.
4. **Distribución y recogida en tienda:** surtido, alistamiento y entrega de pedidos BOPIS.
5. **Identidad y acceso del cliente:** autenticación, datos de cliente y reconciliación de identidades entre canales.
6. **Notificaciones y comunicación:** aviso al cliente y alertas operativas.
7. **Operación y soporte:** visibilidad operativa, diagnóstico y resolución de incidencias.

## Nivel L3 dentro de Gestión de pedidos

| L3 (actividad) | Descripción operativa | Se materializa en la plataforma como |
|---|---|---|
| Crear pedido | Registro con cliente, canal, líneas (sku, cantidad, precio) y tienda de entrega o recolección. | POST /pedidos con Idempotency-Key; evento PedidoCreado. |
| Consultar pedido | Lectura por identificador único. | GET /pedidos/{id}. |
| Buscar pedidos | Búsqueda por cliente, estado y rango de fechas, con paginación. | GET /pedidos?cliente=&estado=&desde=&hasta= con índices MongoDB. |
| Cambiar estado | Transiciones válidas: Creado, Pagado, En preparación, Listo para recoger, Entregado; Cancelado desde Creado o Pagado. Cualquier otra transición se rechaza. | PATCH /pedidos/{id}/estado con versión optimista (409); evento EstadoCambiado. |
| Notificar cambio | Publicación confiable del evento para consumidores externos. | Outbox en la misma transacción; Pub/Sub; consumidor con dead-letter topic. |

## Matriz de madurez breve

| Capacidad L2 | Madurez actual | Objetivo a 12 meses |
|---|---|---|
| Gestión de pedidos | Establecida: dominio hexagonal, eventos, outbox, pruebas estandarizadas. | Optimizada: shard key definido para temporada alta y canary releases. |
| Catálogo y precios | En desarrollo: lectura básica. | Integrado con inventario por tienda en tiempo real. |
| Pagos y cobro | En desarrollo: flujo de pago del pedido. | Integración POS formalizada con anti-corrupción. |
| Recogida en tienda | En desarrollo: estado y notificación dejan el pedido listo para la tienda. | Optimizada: SLA de alistamiento medido por tienda. |
| Identidad y acceso | Planificado | Diseño OAuth2/OIDC aplicado a todos los bordes. |
| Notificaciones | En desarrollo: consumidor de referencia con reintentos. | Establecida: canales push y correo administrados. |
| Operación y soporte | En desarrollo: logs, métricas, trazas y una alerta con runbook. | Establecida: dashboards y cumplimiento de SLOs. |
