# Estrategia de pruebas

Una página: qué se prueba en cada nivel, qué gates detienen el pipeline y cómo se evita que una prueba pase con el código mal.

## Niveles

- **Unitarias de dominio (JUnit 5)** — el agregado `Pedido` y sus objetos de valor sin arrancar Spring ni Mongo: cada transición válida del mapa (Creado→Pagado→En preparación→Listo para recoger→Entregado; Cancelado desde Creado o Pagado), cada transición rechazada con `TransicionInvalidaException`, el invariante del total sobre las líneas y la fábrica `crear()`. JaCoCo mide cobertura de líneas del módulo de dominio con umbral ≥ 80 %; es gate del build, no indicador decorativo.
- **Integración (Testcontainers + emulador)** — contra un MongoDB real: pedido y evento del outbox escritos en la misma transacción; la escritura condicionada con `versionEsperada` obsoleta devuelve 409 sin tocar el documento; la búsqueda por cliente, estado y rango usa los índices declarados (se verifica el plan de ejecución, no solo el resultado). Contra el emulador de Pub/Sub: el relay publica y marca tras la confirmación del broker, y el mensaje que nadie ackéa termina en el dead-letter.
- **Componentes y hooks del frontend (Vitest + Testing Library)** — `AccionesEstado` habilita únicamente las transiciones válidas según el estado cargado; `useCambioEstado` bloquea el doble envío mientras la petición está en curso y ante 409 recarga la versión vigente; `usePedidos` invalida la lista tras una mutación. Tipos derivados del contrato sin `any`, con `tsc --noEmit` como gate.
- **Contrato** — controladores y mensajes se validan contra `docs/03--CONTRATOS/openapi.yaml` y `docs/03--CONTRATOS/asyncapi.yaml`: cada respuesta del servicio pasa su esquema, cada evento publicado pasa el `Envelope`; un cambio incompatible falla aquí, antes de que lo descubra un consumidor.
- **E2E (Gherkin)** — escenarios de negocio contra el stack local con docker-compose: alta, pago y preparación de un pedido hasta su recogida en tienda; dos cambios concurrentes sobre la misma versión (uno gana, el otro recibe 409); el duplicado de un `EstadoCambiado` no duplica la notificación.

## Quality gates del pipeline

build → test → cobertura → imagen → despliegue, en cadena: cada etapa solo corre si la anterior pasó. Si JaCoCo detecta menos del 80 % de cobertura en el dominio, el build falla y no se construye imagen — la corrida se detiene ahí y no llega nada a Artifact Registry ni a Cloud Run. El lint de contratos y `tsc --noEmit` están en la misma cadena.

## Cómo se evita el falso verde

- **Aserción sobre estado persistido, no sobre la respuesta.** Tras el PATCH se releé el documento y se comprueba el `estado` nuevo, la `version` incrementada y el registro pendiente en la outbox; un 200 sin esas tres cosas no prueba nada.
- **Prohibido probar el doble.** Ninguna prueba consiste en simular un puerto para que devuelva X y aseverar que se recibió X: eso solo demuestra que el marco de dobles sabe responder. El doble sirve únicamente para aislar el dominio; en integración el adaptador es real (Mongo de verdad, emulador de Pub/Sub).
- **ArchUnit con el build**, tres reglas duras: el dominio no depende de Spring ni de MongoDB; ningún paquete `domain` o `application` importa clases de `adapter` (los adaptadores no entran al núcleo); los puertos los define la capa de dominio/aplicación y los adaptadores solo los implementan.
- **Mutation testing puntual (PIT)** sobre el paquete del dominio en las versiones candidatas: mutar el mapa de transiciones y el cálculo de totales; un mutante sobreviviente en la máquina de estados es un defecto de prueba y bloquea la liberación hasta cubrirlo.
