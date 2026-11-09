# docs/ — Diseño y arquitectura

Lectura en orden: primero los principios, después la arquitectura y las decisiones,
luego los contratos y al final la estrategia operativa.

## Arquitectura y decisiones (`architecture/`)

- `01--PRINCIPIOS-MISION-VISION.md` — misión, visión y principios que aterrizan cada decisión.
- `02--WARDLEY-MAP.md` — mapa de Wardley: dónde se genera valor y cómo evoluciona cada componente.
- `03--VALUE-CHAIN.md` — cadena de valor desde la compra en app o web hasta la recogida en tienda.
- `04--CAPABILITY-MAPPING.md` — capacidades del Comercio Unificado y quién las posee.
- `05--CUSTOMER-JOURNEY-MAP.md` — recorrido del cliente y de la operación por canal.
- `06--WOW-ARQUITECTURA-REFERENCIA.md` — diagrama de componentes y flujos, con su servicio en GCP.
- `07--SINTESIS-ACT1.md` — síntesis de la primera actividad: qué se construye y por qué.
- `08--MODELO-MONGO.md` — modelo de datos: embebidos, referencias, índices, shard key y outbox.
- `09--SEGURIDAD-API.md` — OIDC, scopes, validación en el borde y manejo de secretos.
- `10--SLOS.md` — objetivos de latencia y throughput justificados, con presupuesto de error.
- `11--ESTRATEGIA-PRUEBAS.md` — niveles de prueba, gates del pipeline y criterios contra el falso verde.
- `12--ESTRATEGIA-LIBERACION.md` — liberación canario y retorno, pensados para temporada alta.
- `15--INFRA-EGRESS.md` — egreso estable a Atlas: VPC propia, Cloud NAT e IP estática allowlisteada.
- `ADR-001-PLATAFORMA-POS-VS-SERVICIOS-LIVERPOOL.md` — el POS del proveedor o servicios propios.
- `ADR-002-DDD-HEXAGONAL-EVENTOS.md` — DDD con hexagonal y eventos como patrón obligatorio.
- `ADR-003-OUTBOX-IDEMPOTENCIA-ORDEN.md` — outbox transaccional, idempotencia y orden por pedido.

## Contratos (`03--CONTRATOS/`)

- `openapi.yaml` — API REST: creación idempotente, consulta, búsqueda paginada y cambio de estado con versión.
- `asyncapi.yaml` — eventos `PedidoCreado` y `EstadoCambiado` sobre un sobre común, con su dead-letter.

## Operación (`08--OPS-PERFORMANCE/`)

- `TERRAFORM.md` — plataforma declarada en `infra/terraform/`: dev y prod, rotación de secretos, destroy y migración del estado.
- `K6-PLAN.md` — plan de carga (búsqueda + cambio de estado) con umbrales amarrados a los SLOs y diagnóstico anticipado de cuellos de botella.
- `OBSERVABILIDAD.md` — logs JSON, trazas OpenTelemetry, política de alerta y dashboard de operaciones.
- `RUNBOOK.md` — respuesta a la alerta: confirmar, diagnosticar (instancias/Mongo/outbox), mitigar y cerrar.
- `X1-BUILD-VS-BUY.md` — motor de búsqueda de pedidos: cuándo construir sobre Mongo y cuándo comprar un buscador administrado, con costo y riesgo.
- `X2-IA-GENERATIVA.md` — dónde tendría sentido IA generativa en el flujo de pedido: costo, latencia y tratamiento de datos personales.

## Plan y evolución (`ROADMAP.md`, `MEJORAS.md`)

- `ROADMAP.md` — qué queda antes de cerrar la entrega, qué sigue después y la deuda técnica identificada.
- `MEJORAS.md` — mejoras priorizadas habilitadas por el diseño: Helm, recorte de dependencias, frontend, contratos, ambientes, canario automático, dashboard y micro-frontends.
