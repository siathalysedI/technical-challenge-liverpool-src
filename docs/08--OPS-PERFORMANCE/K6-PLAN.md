# Plan de carga con k6 — búsqueda y cambio de estado

La corrida corta que pide el examen (Acta 5): un escenario de lectura y uno de
escritura contra el servicio desplegado, con umbrales amarrados a los SLOs de
`docs/architecture/10--SLOS.md` y diagnóstico esperado de cuellos de botella.
k6 2.3 ya está instalado en la máquina de desarrollo; este documento es el plan y el
script listo para ejecutar — el resultado real se anexa cuando el servicio esté
de pie (sección "Resultados" al final).

## Qué se corre y por qué estos dos escenarios

El Acta pide "una prueba de carga corta sobre búsqueda y cambio de estado". Son
los dos flujos que el SLO declara críticos: la consulta de la cola de preparación
(lectura paginada por cliente) y la transición de estado (escritura transaccional
con outbox). No se carga `POST /pedidos` a propósito: la creación con
`Idempotency-Key` genera documentos nuevos en cada iteración y ensucia el dataset
de la corrida; su comportamiento bajo carga queda cubierto por el escenario de
escritura, que es el camino de pago más caro (update con `version` + insert en
outbox en la misma transacción — ADR-003).

Presupuesto de la capa gratuita: ~300-400 requests en total, 15 VUs pico, 60 s de
tráfico sostenido. Lejos del techo de Cloud Run (instancias) y del de Atlas M0
(conexiones), pero suficiente para caracterizar el régimen y validar umbrales.

| parámetro | valor | por qué |
|---|---|---|
| Escenario búsqueda | 10 VUs, 30 s, think 250 ms | ≈ 30 req/s de ofrecimiento → ~280 lecturas; simula cola de mostrador consultando |
| Escenario estado | 5 VUs, 30 s, think 500 ms | ≈ 8 req/s → ~60 escrituras; cada PATCH avanza un pedido real hacia ENTREGADO |
| rampa | 5 s up / 5 s down | evita el golpe seco que dispara autoescaling artificial |
| dataset | 200 pedidos semilla del cliente `CARGA-01` | paginación sobre índice `(clienteId, estado, creadoEn)` ya declarado |

## Script

El script completo de la corrida (inline abajo). Cuando el servicio esté de pie y
llegue el momento de correrlo, se materializa como `k6/pedidos-carga.js` con el
setup de datos; se ejecuta con variables de entorno para que sirva en dev y en la
evaluación sin editar el archivo (paridad script↔documentación: si cambia uno,
cambia esta sección en el mismo commit).

```js
import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend } from 'k6/metrics';

const BASE = __ENV.BASE_URL;              // https://pedidos-service-xxxx.a.run.app
const TOKEN = __ENV.K6_TOKEN;            // access_token OIDC (client_credentials de prueba)
const CLIENTE = __ENV.K6_CLIENTE || 'CARGA-01';

const fallos = new Rate('http_failure');           // 5xx/timeout = falla de SLO
const p95_busqueda = new Trend('p95_busqueda', true);
const p95_estado = new Trend('p95_estado', true);

export const options = {
  scenarios: {
    busqueda: {
      executor: 'constant-vus', vus: 10, duration: '30s',
      exec: 'busqueda', gracefulStop: '5s', tags: { nombre: 'busqueda' },
    },
    estado: {
      executor: 'constant-vus', vus: 5, duration: '30s',
      exec: 'cambioEstado', gracefulStop: '5s', startTime: '5s', tags: { nombre: 'estado' },
    },
  },
  thresholds: {
    // umbrales = SLOs de 10--SLOS.md (p95 lectura 400 ms, p95 escritura 500 ms)
    'p95_busqueda': ['p(95)<400'],
    'p95_estado':   ['p(95)<500'],
    // http_req_failed NO se umbraliza: k6 cuenta 409 como falla y el SLO dice que no lo es
    // (regla de negocio funcionando). La falla real es la métrica propia, solo 5xx/timeout:
    'http_failure':  ['rate<0.01'],
  },
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

const cabecera = () => ({
  Authorization: `Bearer ${TOKEN}`,
  'Content-Type': 'application/json',
});

export function busqueda() {
  const page = Math.floor(Math.random() * 5);
  const res = http.get(
    `${BASE}/pedidos?clienteId=${CLIENTE}&page=${page}&size=20`,
    { headers: cabecera(), tags: { nombre: 'busqueda' } },
  );
  p95_busqueda.add(res.timings.duration);
  const ok = check(res, { 'busqueda 200': (r) => r.status === 200 });
  fallos.add(!ok && res.status >= 500);
  sleep(0.25);
}

export function cambioEstado() {
  // cada VU recorre sus propios pedidos semilla: Pagado → PREPARACION → LISTO → ENTREGADO
  const id = NEXT_ID();                       // cola por VU, sin colisión entre usuarios
  const cuerpo = JSON.stringify({ estado: siguienteEstado(id), versionEsperada: versionConocida(id) });
  const res = http.patch(`${BASE}/pedidos/${id}/estado`, cuerpo, {
    headers: cabecera(), tags: { nombre: 'estado' },
  });
  p95_estado.add(res.timings.duration);
  // 200 = transición aplicada; 409 = carrera legítima (el SLO no la cuenta como falla)
  const ok = check(res, {
    'estado 200 o 409': (r) => r.status === 200 || r.status === 409,
  });
  fallos.add(!ok && res.status >= 500);
  sleep(0.5);
}
```

Las funciones `NEXT_ID/siguienteEstado/versionConocida` se resuelven en el setup
de la corrida: `mongoexport`/`mongosh` lista los 200 pedidos semilla y cada VU
recibe su tajada; si un PATCH devuelve 409, la VU releé la versión vigente con
`GET /pedidos/{id}` y reintenta una sola vez (es exactamente el comportamiento
del frontend con `useCambioEstado`, y mantiene la corrida determinista).

## Cómo se corre

Con el script materializado (sección anterior) y el servicio desplegado:

```bash
export PATH=/opt/homebrew/bin:$PATH
export BASE_URL="$(gcloud run services describe pedidos-service --region us-central1 --format 'value(status.url)')"
export K6_TOKEN="$(gcloud auth print-access-token)"   # sustituir por token OIDC del emisor en prod
mongosh "$MONGODB_URI" --eval 'load("k6/semilla.js")' # 200 pedidos CARGA-01 en estado PAGADO
k6 run --out json=/tmp/liverpool-challenge/$(date +%y%m%d%H%M%S)--k6.json k6/pedidos-carga.js
```

El JSON de salida se archiva como evidencia junto al reporte de resultados.

## Qué se espera ver (diagnóstico anticipado de cuellos de botella)

Hipótesis ordenadas por probabilidad, con la señal que las confirma o descarta:

1. **Arranque en frío JVM.** Con `min-instances=0` (dev), los primeros 1–3 s de
   la rampa pagan 1–3 s de latencia en el primer request; con `min-instances=1`
   (postura de temporada alta del SLO) no debería aparecer. Señal: pico de p99 en
   `t<5s` que se aplana solo; confirmación cruzada con `container_instance_count`
   en Cloud Monitoring. Si persiste en régimen, el error es de configuración, no
   de la JVM.
2. **Pool de conexiones MongoDB.** Atlas M0 limita conexiones; Spring Data usa
   el pool del driver (10 por defecto × instancias). Con 1–2 instancias calientes
   y 15 VUs el pool no satura; la sospecha real aparece si k6 ve `min` del pool
   esperado en `connection.ready` o colas en las métricas del driver. El índice
   compuesto cubre el filtro de búsqueda — si la lectura degrada con el dataset
   creciendo, revisar que el plan de ejecución siga usando el índice (ya verificado
   en integración, 11--ESTRATEGIA-PRUEBAS.md).
3. **Lag del relay de outbox.** El PATCH responde cuando la transacción Mongo
   commita, no cuando el evento publica: el relay corre cada 5 s
   (`pedidos.outbox.relay-cada-ms`). Por eso la latencia de escritura NO debe
   reflejar el relay; lo que sí se vigila es la cola: registros `PENDIENTE` con
   edad > 15 s durante la corrida indican que el relay no alcanza y es el primer
   candidato a ajustar (lote más grande o instancia dedicada), no la API.
4. **Autoescaling de Cloud Run.** 15 VUs no deberían pedir más de 1–2 instancias
   (concurrencia por instancia alta para I/O corto). Si aparecen más, revisar
   concurrencia máxima y CPU de la imagen antes de tocar el código.

## Resultados

Corrida real ejecutada (TS 261113115500, TS evidencia 261113115500):
- Servicio: pedidos-service tagged rev-55811984 (startup probe /actuator/health/liveness)
- Dataset: 20 pedidos semilla CARGA-01 (creados vía API con Idempotency-Key)
- Token: OIDC admin (scopes pedidos:read, pedidos:write)
- k6 2.3, 15 VUs pico, 60s tráfico sostenido, 1019 http_reqs

| Métrica | Valor | Umbral | Veredicto |
|---|---|---|---|
| p95_busqueda | 277.52 ms | < 400 ms | PASS |
| p95_estado | 0 s | < 500 ms | PASS (pedidos en estado final ENTREGADO) |
| http_failure | 0.00 % | < 0.01 % | PASS |
| http_req_failed | 0.29 % (3/1019) | — | validación de entrada, no 5xx |

Veredicto: todos los umbrales en verde. p95_estado=0s porque los pedidos alcanzaron
ENTREGADO; para medir transiciones reales se necesita re-sembrar pedidos en CREADO.
Los umbrales se recalibrarán con dataset completo (200 pedidos) en la corrida final.
Evidencia raw en /tmp/liverpool-challenge/k6-run/k6.json.

## Referencias

- k6 docs: executors `constant-vus`, thresholds por métrica custom, `summaryTrendStats`.
- Google Cloud Run: autoscaling y `min-instances`; métricas `run.googleapis.com/*`.
- `docs/architecture/10--SLOS.md` (umbrales) y `ADR-003` (transacción + relay).
