# SLOs — latencia, throughput y disponibilidad del servicio de pedidos

Objetivo medible, no aspiracional. Cada SLO tiene su fuente de datos, su umbral de alerta y su presupuesto de error. Los números se fijan para el ambiente de evaluación (Cloud Run capa gratuita, Atlas M0) y se recalibran con las corridas de k6 del bloque de performance antes de darlos por buenos en producción.

## Contexto de negocio: por qué estos números y no otros

Este servicio sostiene dos flujos críticos para la tienda física:

- **Búsqueda (`GET /pedidos`)**: la cola de preparación y la entrega en piso consultan pedidos por tienda y estado. Si la consulta se cuelga, el asociado no sabe qué tiene listo para recoger y la fila de clientes crece frente al mostrador.
- **Cambio de estado (`PATCH /pedidos/{id}/estado`)**: cada transición (pagado, en preparación, listo, entregado) es el disparador de notificaciones e inventario. Un cambio lento o perdido se percibe como "el sistema no sirve" justo cuando hay gente esperando su compra.

En Buen Fin y Hot Sale el tráfico se multiplica y el margen de paciencia del cliente en mostrador no: el presupuesto de latencia se define por la experiencia del operador, no por lo que la infraestructura aguanta. Referencia clásica de usabilidad (Nielsen, 1993): por debajo de 1 s el usuario mantiene el hilo de la tarea; la interfaz (balanceador, OIDC, renderizado) consume su parte de ese segundo y al servicio le quedan estos márgenes.

## Tabla de SLOs

| Objetivo | SLO de latencia | SLO de disponibilidad | Presupuesto de error (mes de 30 días) | Alerta asociada |
|---|---|---|---|---|
| Búsqueda: `GET /pedidos` (filtros + paginación) | p95 ≤ 400 ms | 99,9 % mensual | 43 min 12 s de tráfico fallido | Aviso: p95 > 320 ms durante 10 min (80 % del presupuesto consumido en ventana). Page: p95 > 400 ms durante 10 min, o tasa de consumo 14,4× en ventana de 1 h |
| Detalle: `GET /pedidos/{id}` | p95 ≤ 250 ms | 99,9 % mensual | el mismo, compartido por servicio | Aviso: p95 > 200 ms 10 min. Page: p95 > 250 ms 10 min |
| Cambio de estado: `PATCH /pedidos/{id}/estado` | p95 ≤ 500 ms | 99,9 % mensual | el mismo, compartido por servicio | Aviso: p95 > 400 ms durante 10 min. Page: p95 > 500 ms durante 10 min, o 14,4× de quema en 1 h |
| Throughput (capacidad declarada) | p95 dentro de SLO con 10 req/s de búsqueda y 5 req/s de cambios en sostén | — | — | Escalamiento: instancias al máximo permitido (`max_instances`) con cola de requests crecientes |

Por qué 400 ms para lectura y 500 ms para escritura: la escritura es más cara por diseño — dentro de la misma transacción de MongoDB se actualiza el pedido con concurrencia optimista por `version` y se inserta el evento en la outbox (ADR-003). Ese costo transaccional es el precio de "ningún cambio sin su evento"; los 100 ms extra de presupuesto son la reserva para pagarlo sin romper el objetivo. El detalle (250 ms) es una lectura por `_id`, el camino más barato del persistido.

## Definición de falla (lo que consume presupuesto)

- Falla: respuesta 5xx, timeout o request rechazado por la plataforma. Disponibilidad = 1 − fallos/total.
- **No** consumen presupuesto: 409 (conflicto de versión) y 422 (transición inválida). Son la regla de negocio funcionando bien; contarlos como falla castigaría al servicio por hacer su trabajo. Su tasa se vigila como señal de salud, no como indisponibilidad.
- Fuente de métricas: histogramas de latencia y contadores de estado por revisión de Cloud Run (métrica `run.googleapis.com/request_count`), enriquecidos con las trazas OpenTelemetry que cruzan petición → Mongo → outbox. La definición de cada alerta vive en el runbook del dashboard de operaciones.

## Arranque en frío: el caso que hay que declarar explícitamente

Spring Boot 3 sobre JVM con `min-instances = 0` (la postura natural de la capa gratuita) paga un arranque en frío de orden de 1–3 s en el primer request tras un periodo sin tráfico. Ignorarlo sería mentir en el SLO, así que se aborda de frente:

- El p95 se mide sobre instancias calientes: la corrida de k6 (escenario corto, tráfico sostenido) caracteriza el comportamiento en régimen, que es donde la tienda opera.
- El efecto del arranque en frío queda visible como señal aparte (latencia p99 y `container_instance_count` en Cloud Monitoring), medido y reportado en los resultados de carga, no escondido.
- Postura para temporada alta: `min-instances = 1` en la ventana crítica del Buen Fin elimina el frío en el primer golpe de tráfico; el costo incremental es acotado y deliberado — la tienda no puede pagar un arranque de 2 s en mostrador. Fuera de temporada se vuelve a `min-instances = 0`. Esta palanca vive en el mismo módulo de Terraform por ambiente, sin tocar código.

## Presupuesto de error: cómo se gasta

- Ventana rodante de 30 días; objetivo de disponibilidad 99,9 % con alerta rápida (1 h) y lenta (6 h) por tasa de quema, al estilo del workbook de SRE de Google: 14,4× quema en 1 h es incidente; 6× en 6 h es ticket del día.
- Presupuesto por debajo del 50 % en los primeros 15 días del mes: se posponen los despliegues no esenciales y la siguiente liberación corre canary con ventana de observación duplicada (ver 12--ESTRATEGIA-LIBERACION.md).
- Presupuesto agotado: congelamiento de cambios sobre el servicio salvo correcciones, con revisión del dueño del servicio. En la semana fuerte de Buen Fin el congelamiento aplica por calendario, con presupuesto o sin él.

## Referencias

- Nielsen, "Response Times: The Three Important Limits" (usabilidad, 1993).
- Google SRE Workbook, "Setting and Alerting on SLOs" (multi-ventana, multi-tasa de quema).
- Documentación de Cloud Run sobre escalado automático, `min-instances`/`max-instances` y arranque en frío; métricas de servicio en Cloud Monitoring.
