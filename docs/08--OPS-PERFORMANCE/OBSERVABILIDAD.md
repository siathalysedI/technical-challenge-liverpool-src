# Observabilidad — logs, trazas, alerta y dashboard

Las tres señales sobre el servicio desplegado: qué se registra, cómo se hilan las
peticiones y cuándo se avisa a alguien. Todo sobre servicios gestionados de GCP
(Cloud Logging, Cloud Trace, Cloud Monitoring) — sin stack propio que mantener,
que es la decisión de plataforma de ADR-001. El runbook de respuesta vive en
`RUNBOOK.md`.

## Logs estructurados (Cloud Logging)

El servicio escribe JSON de una línea por evento al stdout; Cloud Run lo captura
en Cloud Logging sin agente. Spring Boot 3.5 lo trae nativo con una propiedad —
`logging.structured.format.console=ecs` — sin dependencia extra. **Estado actual:
pendiente de aplicar** (el arranque en el challenge priorizó el dominio; es un
cambio de configuración, no de código, y va con su propia prueba de humo antes de
produción). Mientras no esté aplicado, Cloud Logging indexa el texto plano y la
búsqueda por campo no funciona: se dice aquí para que nadie descubra el hueco con
la alerta encendida.

Campos mínimos por registro (adiciones al MDC vía `Mapped Diagnostic Context`,
filin en el filtro REST):

| campo | ejemplo | por qué |
|---|---|---|
| `trace_id` / `span_id` | OTel W3C | cruza log ↔ traza (Cloud Logging enlaza con Trace Console) |
| `severity` | `INFO/ERROR` | filtro y la política de alerta de errores |
| `service` | `pedidos-service` | dos servicios (backend/frontend) en el mismo proyecto |
| `revision` | `pedidos-service-00007x` | el canario de `cd.yml` exige saber a qué revisión pertenece cada log |
| `pedido_id` | `652f…` | identidad de negocio del agregado en toda transición |
| `estado` | `LISTO` | transición aplicada o rechazada (409/422 se registran como señal de salud, no como falla — mismo criterio que el SLO) |
| `latencia_ms` | `38` | latencia medida por el propio servicio, para confrontar con la métrica de plataforma |
| `cliente_id` | `CARGA-01` | sujeto de la búsqueda; **nunca** datos de pago ni tokens |

Consulta típica (una transición lenta con su traza):

```
resource.labels.service_name="pedidos-service"
jsonPayload.latencia_ms>500 OR severity="ERROR"
```

## Trazas (Cloud Trace, OpenTelemetry)

Un request de entrada = una traza con spans de los saltos que el Acta 5 exige
poder diagnosticar: `REST → dominio → Mongo → outbox → Pub/Sub`. El camino de
menor fricción es auto-instrumentación: el agente OTel Java (attach por
`JAVA_TOOL_OPTIONS=-javaagent:/otel/opentelemetry-javaagent.jar` en la imagen,
exportador OTLP al Collector gestionado de Cloud, endpoint
`otlp.googleapis.com` con WIF de la `pedidos-sa`) sin tocar una línea de código
de aplicación; los spans de Spring MVC, Mongo driver y HTTP salen solos. Los dos
spans propios que faltan por el auto-mapeo se marcan con `@WithSpan` en cuanto
exista el API de instrumentación: `outbox.relay` (ciclo del relay cada 5 s,
`pedidos.outbox.relay-cada-ms`) y `pubsub.push` (entrada del listener), porque
son los dos tramos async donde el usuario pierde la cuenta de dónde se fue el
tiempo. **Muestra:** 100 % en dev; en producción se mantiene trazado completo por
el bajo volumen del challenge — con tráfico de tienda real se bajaría al head-based
sampling que dictate el costo.

Muestreo de la corrida k6: cada request del script lleva `traceparent` de k6 o
se capturan trace IDs del JSON de salida → cada percentile fallido se abre en el
Trace Explorer con su log al lado.

## Alerta (Cloud Monitoring)

La alerta del Acta, concretada en la política que implementa la tabla de
`10--SLOS.md` (umbral de página p95 escritura):

- **Condición:** latencia p95 del servicio `pedidos-service` > 500 ms mantenida
  5 min (ventana de evaluación de 1 min sobre la métrica
  `run.googleapis.com/request_latencies` bucket p95, agregada por
  `service_name+location`). Nota de honestidad: el SLO define page a 10 min con
  14,4× de quema; esta política es la simplificación del challenge (5 min) y el
  workbook de SRE es la referencia para re-escribirla multi-ventana cuando haya
  presupuesto de error real.
- **Canal:** notificación por email al equipo de operación durante la evaluación (canal
  `ops-owner-email`); Slack/PagerDuty se enlazan igual sobre el mismo canal.
- **Escalada:** la alerta abre el `RUNBOOK.md`; no se auto-mitiga.
- **Compañeras (mínimas, mismo archivo):** tasa de error 5xx > 1 %/5 min (la
  definición de falla del SLO), cola del DLQ `pedidos-evento-dlq` > 0 mensajes
  (evidencia de eventos que nadie ackéa — garantías del outbox), y antigüedad
  máxima de registro `PENDIENTE` en outbox > 60 s (relay atascado, el punto 3 del
  diagnóstico de `K6-PLAN.md`).

El HCL correspondiente (aún no declarado en `infra/terraform/` — moverlo allí es
el siguiente paso del módulo, ver nota en `TERRAFORM.md`):

```hcl
resource "google_monitoring_alert_policy" "p95_latencia" {
  display_name = "pedidos-service: p95 > 500ms (5 min)"
  combiner     = "OR"
  notification_channels = [google_monitoring_notification_channel.owner.id]
  conditions {
    display_name = "latencia p95 sostenida"
    condition_threshold {
      filter          = "metric.type=\"run.googleapis.com/request_latencies\" resource.type=\"cloud_run_revision\" metric.label.\"service_name\"=\"pedidos-service\""
      aggregations {
        alignment_period   = "60s"
        period_duration    = "300s"
        # percentiles sobre métrica de distribución: aligner de percentil +
        # EXPAND_ON_SUMMARY_VALUE (combinación que exige la API v3 de Monitoring)
        per_series_aligner = "ALIGN_PERCENTILE_95"
        expand_aligner     = "EXPAND_ON_SUMMARY_VALUE"
      }
      duration        = "300s"
      comparison      = "COMPARISON_GT"
      threshold_value = 500   # ms — page del SLO de escritura
    }
  }
}
```

## Dashboard (extra X6)

Un dashboard de operaciones en Cloud Monitoring (JSON exportable, lo declara el
mismo módulo cuando se migre la alerta), cuatro filas:

1. **Tráfico:** `request_count` por revisión (la escalera del canario de `cd.yml`
   se lee aquí), tasa por endpoint (tag `route` del span de entrada).
2. **Latencia:** heatmap de percentiles p50/p90/p95/p99 por `route`, con las
   líneas de SLO (400/500 ms) como umbral visual.
3. **Errores y presupuesto:** 5xx/min, 409/min (señal de carrera, no falla),
   presupuesto de error restante del mes (derivada de la disponibilidad 99,9 %).
4. **Asincronía:** lag del outbox (antigüedad del `PENDIENTE` más viejo), mensajes
   publicados por relay, profundidad del DLQ, suscripciones con retry alto.

Regla de oro que sostiene todo lo anterior: ninguna alerta dispara sin página
(`RUNBOOK.md`) que explique en tres pasos cómo confirmarla, y ninguna métrica se
inventa si no hay un problema que ayude a ver. Los cuatro bloques tienen su
destinatario: el pipeline de canario (fila 1), el SLO (fila 2-3), el outbox
(fila 4).

## Referencias

- Spring Boot Reference: Structured Logging (`logging.structured.format.*`).
- OpenTelemetry Java agent / Google Cloud Managed Service for OpenTelemetry.
- Google SRE Workbook: alerting on SLOs (multi-window, multi-burn-rate).
- Cloud Monitoring: alert policy `condition_threshold` sobre métricas de Cloud Run.
