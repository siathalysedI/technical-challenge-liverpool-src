# backend/ — Servicio de pedidos

Módulo Maven (Java 17, Spring Boot 3) con estructura hexagonal: `domain` guarda el
agregado `Pedido`, su máquina de estados, sus objetos de valor y sus eventos, en Java
puro sin Spring ni MongoDB; `application` define los puertos y los casos de uso;
`adapter` los implementa: entrada REST y consumidor de Pub/Sub, salida a Mongo y al
broker, con el outbox escrito en la misma transacción que el cambio.

El build valida con ArchUnit que dominio y aplicación no importan adaptadores, con
gate de cobertura del dominio y regla de que la entrada REST/Pub/Sub no toque las
salidas. El diseño está en `docs/architecture/` y los contratos en
`docs/03--CONTRATOS/`.
