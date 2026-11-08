# Runbook — respuesta a alertas de pedidos-service

Procedimiento de respuesta para las alertas definidas en `OBSERVABILIDAD.md`, en
el orden en que se lee bajo incidente: confirmar → diagnosticar → mitigar →
registrar. Cada paso es un comando copy-paste con su salida esperada; la
reproducibilidad aplica igual que en `K6-PLAN.md` (evidencia en `/tmp/
liverpool-challenge/<TS>/`).

Alerta que dispara este documento (la principal del Acta 5):

> **ALERTA: pedidos-service — latencia p95 > 500 ms sostenida 5 min** (página).
> Compañeras que reutilizan el mismo camino: 5xx > 1 % en 5 min, DLQ con
> mensajes, outbox con `PENDIENTE` > 60 s.

Contexto rápido antes de tocar nada: ¿coincide con un despliegue? Revisar la
última corrida de `cd.yml` y el estado de la escalera de tráfico del canario —
si la alerta se levantó minutos después de mover tráfico a una revisión nueva,
la hipótesis 1 es la revisión y se va directo al paso 5 (retorno).

## 1. Confirmar que es real y acotar el daño

```bash
export PATH=/opt/homebrew/bin:$PATH
PROJECT=$(gcloud config get-value project)   # liverpool-princ-eng-exam
# percentil real: Metrics Explorer (la API de time-series no tiene comando gcloud directo):
open "https://console.cloud.google.com/monitoring/metrics-explorer?project=$PROJECT"
# → métrica run.googleapis.com/request_latencies, aligner 95th percentile,
#   agrupar por resource.labels.revision_name, ventana 15 min.
# o más rápido: el dashboard de operaciones, fila "Latencia" con la línea de SLO.
```

Salida esperada: p95 > 500 ms en una o todas las revisiones. **Una sola
revisión** → canario con defecto, paso 5. **Todas** → capacidad/dependencia,
pasos 2–4.

## 2. Verificar instancias y arranque en frío

```bash
gcloud run services describe pedidos-service --region us-central1 \
  --format='value(metadata.annotations)
  spec.template.spec.containerConcurrency'
# curva de instancias + frío: en el panel, o en logs de la primera petición de cada revisión:
gcloud logging read 'resource.labels.service_name="pedidos-service"
  jsonPayload.latencia_ms>=2000' --limit 20 --format='table(timestamp, jsonPayload.revision, jsonPayload.latencia_ms)'
```

Un pico de 1–3 s en `t≈0` de cada revisión = arranque en frío (hipótesis 1 del
`K6-PLAN.md`), esperado con `min-instances=0`. En temporada alta la respuesta es
subirlo, no codear:

```bash
gcloud run services update pedidos-service --region us-central1 --min-instances=1
```

Si el p95 alto persiste con instancias calientes → siguiente paso.

## 3. Mongo: latencia del driver, conexiones, índices

```bash
gcloud logging read 'resource.labels.service_name="pedidos-service"
  (severity="ERROR" OR jsonPayload.severity="ERROR")' --limit 25 --format='table(timestamp, textPayload)'
```

- `MongoSocketReadTimeout` / `connection pool` agotado (Atlas M0 tiene techo bajo
  de conexiones): confirmar en el panel de Atlas → Connection Pool. Mitigación:
  subir concurrencia de instancia para amortizar el pool, o pausar la corrida de
  carga si está en curso. Sin tocar el código de aplicación en el incidente.
- Consultas lentas: el filtro de búsqueda debe usar el índice compuesto
  `(clienteId, estado, creadoEn)`; si un `GET /pedidos` domina la cola de
  latencia, comparar con `docs/architecture/08--MODELO-MONGO.md` y verificar el
  plan con `explain()` desde `mongosh` (la verificación existe en integración —
  si degeneró, es regresión de dataset, no del servicio).

## 4. Outbox y Pub/Sub: el lado async

```bash
# ¿el relay alcanza? antigüedad del registro PENDIENTE más viejo (mongo):
mongosh "$MONGODB_URI" --eval 'db.outbox.find({procesadoEn:null})
  .sort({creadoEn:1}).limit(3).forEach(d=>print(d._id, d.creadoEn, "edad_s:", (Date.now()-d.creadoEn.getTime())/1000))'
# ¿mensajes atorados o en DLQ?:
gcloud pubsub subscriptions describe pedidos-evento-push --format='value(name)'
gcloud pubsub topics subscriptions list pedidos-evento-dlq --format='table(name)' 2>/dev/null
gcloud logging read 'resource.type="cloud_run_revision"
  jsonPayload.msg="relay.publico" OR jsonPayload.evento="estado_cambiado"' --limit 10
```

- `PENDIENTE` con edad > 60 s creciendo = relay atascado → revisar el log del
  ciclo (excepciones al publicar); el ajuste de `pedidos.outbox.relay-cada-ms` o
  del tamaño de lote es config, se hace en la siguiente revisión, no en seco.
- DLQ con mensajes: **nunca se purga en caliente.** Se exporta la evidencia
  (`gcloud pubsub subscriptions pull pedidos-evento-dlq-sub --max-items=50` →
  `/tmp/liverpool-challenge/<TS>/dlq.json`), se identifica el `eventId` fallido y
  se re-publica a mano solo después de arreglada la causa — el orden por pedido
  y la idempotencia del consumidor (ADR-003) hacen segura la reinyección.

## 5. Mitigación final: retorno del canario

Si la alerta apunta a una revisión con defecto (paso 1) o no se acota en 15 min,
se revierte el tráfico sin reconstruir nada (operación de segundos, prometida en
`12--ESTRATEGIA-LIBERACION.md`):

```bash
gcloud run services update-traffic pedidos-service --region us-central1 \
  --to-revisions=PEDIDOS-SERVICE-<ANTERIOR>=100
```

Después del retorno: la revisión sospechosa se deja en 0 % (no se borra: es la
evidencia para el postmortem), y el presupuesto de error manda — si quedó < 50 %
a mitad de mes, la próxima liberación corre canario con ventana duplicada
(criterio de `10--SLOS.md`).

## 6. Cierre y registro

- Evidencia del incidente a `/tmp/liverpool-challenge/<TS>/incidente-<fecha>/`:
  captura del panel, comandos del paso 1–5 con sus salidas, revisión afectada.
- Nota corta en el changelog de la fase correspondiente: qué alerta, cuánto
  duró, qué se movió (`min-instances`, retorno, config relay), qué se evita la
  próxima.
- Escalada: si en 15 min no hay acotamiento, page al owner del servicio y
  decisión explícita de congelar despliegues hasta la revisión. Enlaces
  directos: Cloud Run console (`.../run?project=$PROJECT`), Trace Explorer
  (`.../traces/search?project=$PROJECT`), dashboard de operaciones, alertas
  activas (`.../monitoring/alerts?project=$PROJECT`).

## Tabla resumen

| síntoma | causa probable | acción |
|---|---|---|
| p95 alto solo en rampa de corrida k6 | arranque en frío | `--min-instances=1` en temporada alta |
| p95 alto en una revisión | defecto del canario | `update-traffic` de retorno (paso 5) |
| 5xx + pool agotado en logs | techo Atlas M0 / concurrencia | pausar carga, subir concurrencia de instancia |
| PATCH lento, GET normal, relay atrás | índice o transacción Mongo | `explain()` + comparar con 08--MODELO-MONGO |
| DLQ crece | consumidor falla | evidencia + reinyección manual post-arreglo (paso 4) |

## Referencias

- Google SRE Book/Workbook: incident management, postmortems sin culpa.
- `10--SLOS.md` (definición de falla y presupuesto), `12--ESTRATEGIA-LIBERACION.md`
  (retorno), `ADR-003` (DLQ, idempotencia, orden por pedido).
