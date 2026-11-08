# Servicio de pedidos — Comercio Unificado (BOPIS)

Servicio de referencia para el ciclo de vida del pedido unificado: creación desde app y
web, consulta paginada por cliente y cambio de estado con recogida en tienda (BOPIS).
Nace como la arquitectura que siguen los equipos de Backend, Full Stack y DevOps:
primero se publican el contrato y el diseño, después el código se alinea a ellos.

**Estado actual: fase de diseño.** `docs/` contiene la arquitectura, las decisiones y
los contratos; el servicio y la interfaz llegan en los próximos commits.

## Arquitectura en tres líneas

- **Hexagonal con DDD.** Dominio `Pedido` en Java puro, sin Spring ni MongoDB; los
  puertos los define el núcleo y los adaptadores REST, Mongo y Pub/Sub solo los
  implementan, con reglas ArchUnit verificadas en el build.
- **Eventos con outbox transaccional.** La creación y cada cambio de estado escriben
  su evento en la misma transacción; un relay los publica a Pub/Sub conservando el
  orden por pedido y con cola de mensajes muertos.
- **Convergencia en los extremos.** `Idempotency-Key` en la creación, concurrencia
  optimista con `versionEsperada` en el cambio (409 en conflicto, 422 en transición
  no autorizada) y consumidores idempotentes.

Máquina de estados: `CREADO → PAGADO → EN_PREPARACION → LISTO_PARA_RECOGER →
ENTREGADO`, y `CANCELADO` desde `CREADO` o `PAGADO`. Cualquier otra transición se
rechaza. Errores en `application/problem+json` (RFC 7807).

## Mapa del repositorio

| Ruta | Contenido |
|---|---|
| `docs/architecture/` | Principios, cadena de valor, arquitectura de referencia, modelo Mongo, seguridad, SLOs, pruebas y liberación |
| `docs/architecture/ADR-*` | Decisiones aceptadas: POS del proveedor o servicios propios, hexagonal con eventos, outbox e idempotencia |
| `docs/03--CONTRATOS/` | OpenAPI 3.1 y AsyncAPI 3.0 del servicio: fuente de verdad canónica |
| `docs/MAESTRO-RASTREO.md` | Dónde vive cada requisito: requisito → artefacto → archivo → líneas |
| `backend/` | Servicio de pedidos: Maven, Java 17, Spring Boot 3 |
| `frontend/` | Interfaz de operación: Vite, React, TypeScript |
| `infra/` | Terraform de los recursos en GCP; el compose local vive en la raíz |
| `specs/` | Notas sobre los contratos; los YAML no se duplican aquí |

## Supuestos y restricciones

- Java 17 o superior con Spring Boot 3 y Maven. La hexagonal es obligatoria: no se
  acepta MVC tradicional para este servicio (ADR-002).
- MongoDB: Atlas M0 en GCP para ambientes y Mongo en contenedor local con podman
  para desarrollo. Mismos índices y migraciones en ambos.
- Pub/Sub con emulador en local; en GCP, Cloud Run, Artifact Registry y Secret
  Manager dentro de la capa gratuita que admite el ejercicio.
- Autenticación OIDC con scopes `pedidos:read` y `pedidos:write`; el borde valida
  firma, emisor, audiencia y expiración del JWT.
- Cero credenciales en el repositorio: solo variables de entorno (ver
  `.env.example`) y Secret Manager en la nube.

## Cómo correr en local

Hoy el servicio está en fase de diseño y estos comandos aún no corren: la interfaz y
el backend se entregan en los próximos commits. La secuencia objetivo, una vez
existentes, es:

```bash
podman run -d --name mongo -p 27017:27017 mongo:7      # almacén local
gcloud beta emulators pubsub start --project=local-dev  # broker de mensajes local
mvn -f backend/pom.xml spring-boot:run                  # servicio en :8080
npm --prefix frontend run dev                           # interfaz de operación
```

Las variables del servicio se leen de `.env` (plantilla en `.env.example`); el perfil
`local` apunta al Mongo y al emulador, el perfil `cloud` a Atlas y a Pub/Sub reales.

## Qué falta y cómo lo haría

- **Backend.** Agregado `Pedido` y máquina de estados como dominio puro, puertos de
  aplicación, adaptadores REST/Mongo/Pub/Sub y outbox en la misma transacción que la
  escritura condicionada por versión.
- **Frontend.** Lista con filtros y paginación, y detalle con acciones habilitadas
  solo para transiciones válidas; tipos derivados de OpenAPI sin `any` y estado de
  servidor con TanStack Query.
- **Pruebas.** La pirámide de `docs/architecture/11--ESTRATEGIA-PRUEBAS.md`:
  unitarias de dominio con gate de cobertura, integración contra Mongo real y
  emulador, contrato contra los YAML y E2E en Gherkin.
- **CI/CD.** Cadena compilar → probar → cobertura → imagen → publicar en Artifact
  Registry → desplegar en Cloud Run, con canario 10/50/100 y retorno por revisión.
- **Infraestructura.** Terraform con estado remoto: Cloud Run, Pub/Sub con
  dead-letter, Secret Manager, cuentas de servicio mínimas y ambientes dev/prod.
- **Performance y observabilidad.** Carga corta con k6 en capa gratuita y análisis
  del cuello de botella; logs estructurados con `pedidoId` y trazas que cruzan la
  publicación hasta el consumidor.

## Convenciones mínimas

- `master` siempre estable; el trabajo sale a ramas cortas `feat/<id-descripcion>`
  y vuelve por solicitud de cambio revisada.
- Commits imperativos, pequeños y firmados: un cambio lógico por commit, sin
  prefijos ni códigos internos.
- Un cambio de contrato se hace primero en el YAML de `docs/03--CONTRATOS/` y en el
  mismo commit se regeneran tipos y se ajustan pruebas; la deriva detiene el
  pipeline.
