# ADR-002: DDD con arquitectura hexagonal y eventos

- **Estado:** Aceptado
- **Fecha:** 7 de noviembre de 2026
- **Responsable:** Arquitectura de Comercio Unificado

## Contexto

El ciclo de vida del pedido es la lógica que más cambia en el negocio: nuevas campañas, nuevas reglas de cancelación, nuevos canales de entrega. Al mismo tiempo, el stack está acotado (Spring Boot 3, MongoDB, Pub/Sub) y varios equipos de Backend, Full Stack y DevOps seguirán la misma arquitectura de referencia. MVC tradicional en Spring reúne dominio, framework y persistencia en la misma capa, lo que hace difícil evolucionar sin tocar reglas de negocio y difícil sostener una estrategia de pruebas uniforme entre equipos de distinta seniority.

## Decisión

- Adoptamos DDD con arquitectura hexagonal como patrón obligatorio del servicio de pedidos; descartamos el MVC tradicional.
- El núcleo es un módulo de dominio sin dependencias de Spring ni de MongoDB: el agregado Pedido con sus líneas, sus objetos de valor, sus eventos de dominio y la regla de transiciones válidas (Creado, Pagado, En preparación, Listo para recoger, Entregado; Cancelado desde Creado o Pagado; cualquier otra transición se rechaza).
- Los puertos definen lo que el dominio necesita: entrada REST, salida a persistencia, publicación de eventos, acceso a secretos y tiempo. Los adaptadores (REST en Spring, MongoDB driver, Pub/Sub publisher) dependen de los puertos, no al revés.
- Los eventos de dominio se emiten de manera natural: la misma transición que modifica el agregado registra su evento; OpenAPI describe el contrato de entrada y AsyncAPI describe PedidoCreado y EstadoCambiado como contratos de sistema.

## Consecuencias

- Positivas: la lógica de estados se prueba unitariamente sin arrancar Spring ni Mongo; se puede sustituir adaptadores (por ejemplo, usar un emulador de Pub/Sub en pruebas) sin tocar el dominio; la cobertura del quality gate puede medirse con precisión sobre el módulo de dominio; los contratos publicados permiten que otros equipos avancen en paralelo.
- Negativas: el costo inicial es mayor que un CRUD directo (más capas, más nombres); los desarrolladores acostumbrados al enfoque anotado necesitan una curva de aprendizaje; hay riesgo de sobre-abstracción si se abusa de puertos triviales.
- Mitigación: existe una implementación ejemplar de referencia que conserva el equilibrio; partimos de la convención de la referencia antes que de la creatividad individual; los puertos triviales se mantienen simples a propósito.

## Enlaces

Se apoya en ADR-001 (el adaptador del POS también es un puerto); la entrega de eventos que la hexagonal habilita se regula en ADR-003.
