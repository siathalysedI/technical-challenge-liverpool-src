# Principios, misión y visión del comercio unificado

## Misión

Que un cliente de El Puerto de Liverpool pueda comprar por el canal que prefiera, app o sitio web, y recibir o recoger su pedido con la misma información, el mismo precio y la misma promesa de servicio. El sistema de comercio unificado es el dueño del ciclo de vida del pedido: lo crea, lo consulta, gobierna sus transiciones de estado y publica los eventos que permiten a notificaciones, inventario y tiendas reaccionar a tiempo.

## Visión

Una plataforma de pedidos que opera igual de bien en un martes cualquiera que en Buen Fin y Hot Sale, que crece por canales (app, web, y en el futuro kioscos y marketplaces) sin reescribir el núcleo, y que las tiendas físicas perciben como parte de su operación diaria, no como un factor externo de fricción. La plataforma POS del proveedor opera la caja; los servicios propios de Liverpool son la fuente de verdad del pedido y de su estado.

## Principios de arquitectura

1. **Dominio primero.** Las decisiones de modelado nacen del negocio (pedido, líneas, estados, tienda de recogida), no de la tecnología. El agregado `Pedido` y sus reglas de transición viven en un módulo de dominio sin dependencias de Spring ni de MongoDB. Justificación: el caso de negocio cambia cada temporada comercial; el motor de persistencia no debería dictar el modelo.

2. **Hexagonal, no MVC.** Cada servicio expone puertos (REST, mensajería, persistencia, secretos) y las dependencias apuntan hacia adentro. Los adaptadores son reemplazables; el núcleo no. Justificación: hoy es Pub/Sub y MongoDB; el principio nos deja cambiar de broker o de base sin reescribir reglas de negocio.

3. **Eventos como contratos de sistema.** Cada creación y cambio de estado publica un evento versionado con AsyncAPI, y los consumidores tratan esos eventos como API pública. Justificación: notificaciones, inventario y tiendas reaccionan sin acoplarse temporalmente al servicio de pedidos.

4. **Ningún cambio guardado sin su evento.** La escritura del estado y la garantía del evento ocurren en la misma transacción (outbox). Un pedido guardado sin su evento o un evento de un cambio que no se guardó son defectos de arquitectura, no incidentes de operación. Justificación: los sistemas downstream toman decisiones con lo que publicamos; un evento fantasma o perdido corrompe inventario y notificaciones.

5. **Idempotencia en los bordes.** La creación acepta `Idempotency-Key`; los consumidores deduplican por identificador de evento. Se asume que la red y el broker entregan al menos una vez. Justificación: los reintentos son la norma, no la excepción; el duplicado debe ser inocuo.

6. **Anti-corrupción en la frontera del POS.** La plataforma POS del proveedor se integra por un adaptador con traducción explícita de modelos. El vocabulario del proveedor no contamina el modelo de pedidos de Liverpool. Justificación: el POS es de terceros y cambia por su propio calendario; la traducción aísla el impacto.

7. **Seguridad y secretos por diseño.** Validación de entrada en todos los bordes, secretos solo en Secret Manager, autenticación OAuth2/OIDC a nivel de diseño, service accounts con permiso mínimo. Justificación: un retailer con datos de crédito no puede tratar la seguridad como fase final.

8. **Observabilidad de punta a punta.** Logs estructurados, métricas y trazas que crucen la publicación del evento; SLOs declarados y alertas con runbook. Lo que no se observa no se opera. Justificación: el diagnóstico en vivo ante una falla es parte del trabajo, no un ejercicio académico.

9. **Evolución con quality gates.** Cada cambio pasa un gate de cobertura sobre el dominio en el pipeline, pruebas de integración contra MongoDB y Pub/Sub, y revisión de contratos. Los gates no son burocracia: son el mínimo que sostiene la velocidad a largo plazo. Justificación: equipos de Backend, Full Stack y DevOps de distinta seniority siguen una misma arquitectura de referencia; los gates la hacen verificable.

10. **Priorización honesta.** Cuando el tiempo no alcanza, la entrega se recorta por prioridad declarada (arquitectura, servicio y eventos, despliegue) y lo pendiente se documenta en el README con un plan concreto, no se oculta. Justificación: la credibilidad técnica incluye saber decir qué quedó fuera y por qué.

## Cómo se practica la arquitectura en este equipo

- **Decisiones en archivos, no en conversaciones.** Toda decisión relevante se registra como ADR corto (Estado, Contexto, Decisión, Consecuencias). Un ADR de una página que cualquiera puede leer vale más que un documento de 40 páginas que nadie abre.
- **Diagrama como contrato social.** El diagrama de arquitectura es la primera pieza; si un equipo se pregunta dónde va algo, la respuesta debe estar en el diagrama y en los ADRs, no en la memoria de una persona.
- **Quality gates verificables.** Cobertura del dominio, pruebas de integración, contratos OpenAPI/AsyncAPI publicados antes o junto con el código. El pipeline detiene el despliegue si el gate falla; eso es lo que da a la estrategia de pruebas su fuerza real.
- **Evolución frente a predicción.** Preferimos decisiones reversibles, revisamos los ADRs cuando el contexto cambia, y las revisiones de Cloud Run con división de tráfico nos permiten correr experimentos reales de bajo riesgo en producción.
- **El Principal Engineer demuestra con código.** La arquitectura de referencia existe para que otros la sigan; la forma de validarla es una implementación ejemplar desplegada y operando en GCP, no una presentación.
