# ADR-003: entrega de eventos con outbox, idempotencia y orden

- **Estado:** Aceptado
- **Fecha:** 7 de noviembre de 2026
- **Responsable:** Arquitectura de Comercio Unificado

## Contexto

Cada creación y cada cambio de estado del pedido publica un evento que otros sistemas consumen: notificaciones, inventario, tiendas. Pub/Sub entrega el mensaje al menos una vez, sin orden global garantizado: un consumidor puede recibir el mismo EstadoCambiado dos veces, o recibirlo antes de que el cambio quede persistido si publicamos dentro de la transacción. Un evento de un cambio que no se guardó, o un cambio guardado sin su evento, corrompe inventario y notificaciones. Este servicio coordina tiendas físicas en temporada alta; la entrega de eventos es parte de la promesa de negocio, no un detalle.

## Decisión

- **Outbox:** el evento se escribe en una colección outbox de MongoDB dentro de la misma transacción del cambio de estado. Un proceso aparte relee la outbox y publica en Pub/Sub, y solo marca el registro como publicado cuando el broker lo confirma. Regla: ningún evento de un cambio que no se guardó y ningún cambio guardado sin su evento.
- **Idempotencia en producción:** la creación acepta Idempotency-Key y devuelve la misma respuesta ante el reenvío; el consumidor de EstadoCambiado deduplica por identificador de evento (id único del mensaje o versión del agregado) para que el duplicado sea inocuo.
- **Orden:** el orden relevante es el de cada pedido, no el global. El evento incluye la versión optimista del agregado; el consumidor descarta o difiere un evento de versión menor a la ya procesada para el mismo pedido. Así se sostiene el orden por pedido sin imponer un orden global en Pub/Sub.
- **Dead letter:** el tema tiene dead-letter topic y política definida en Terraform; el consumidor reintenta un número acotado de veces antes de descargar el mensaje a la DLQ, y la DLQ tiene alerta con runbook.

## Consecuencias

- Positivas: la consistencia del evento con el estado persistido es transaccional; los reintentos de red o del broker son parte del diseño y no incidentes; un consumidor lento o que reinicia no rompe la operación; la entrega ordenada por pedido preserva el orden que el negocio percibe sin pagar el costo de un orden global.
- Negativas: el proceso de relay introduce latencia adicional entre el cambio de estado y el evento en el broker; hay que operar la limpieza de la outbox y vigilar su tamaño; el consumidor necesita almacenar el último estado por pedido para aplicar el orden.
- Mitigación: el relay es una tarea ligera con métrica de retraso y alerta; la limpieza de la outbox va condicionada a `guardado + publicado`, y forma parte del mismo ciclo; el consumidor de referencia ya implementa la deduplicación y sirve de estándar a los demás equipos.

## Enlaces

Consecuencia directa del patrón elegido en ADR-002; el cumplimiento de esta decisión se mide en pruebas de integración con Testcontainers y el emulador de Pub/Sub.
