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
