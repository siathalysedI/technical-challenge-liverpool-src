# ADR-001: plataforma POS del proveedor versus servicios propios de Liverpool

- **Estado:** Aceptado
- **Fecha:** 7 de noviembre de 2026
- **Responsable:** Arquitectura de Comercio Unificado

## Contexto

El Puerto de Liverpool opera tiendas físicas con una plataforma POS suministrada por un proveedor. La nueva plataforma de pedidos unificados debe coexistir con ella: los pedidos se crean en la app y en el sitio web, y una fracción se recoge en tienda, donde el cobro, el retiro o la devolución se ejecutan en la caja del proveedor. La pregunta es la frontera: qué se ejecuta dentro del POS del proveedor y qué vive en servicios propios de Liverpool.

## Decisión

1. El POS del proveedor conserva la operación de caja en tienda: cobro y devolución físicos, punto de retiro y transacciones del asociado. No reconstruimos la caja; es un dominio maduro que ya cumple regulación, fiscalización y operación de piso. Es buy, y la compra incluye su calendario de cambios.
2. Los servicios propios de Liverpool son la fuente de verdad del pedido: creación, ciclo de estados (Creado, Pagado, En preparación, Listo para recoger, Entregado, Cancelado), historial, publicación de eventos y las búsquedas del área de operación. Lo que diferencia a Liverpool, cómo vende y cómo promete servicio, se construye adentro.
3. La integración entre ambos es un adaptador de anti-corrupción: traducciones explícitas entre el vocabulario del proveedor y el agregado Pedido. Ni el proveedor conoce Mongo, ni nuestro dominio conoce el modelo del proveedor.

## Consecuencias

- Positivas: el modelo de pedidos evoluciona con el calendario comercial de Liverpool sin depender del roadmap del proveedor; la caja fiscaliza y la plataforma coordina; la frontera del third-party queda contenida en un adaptador con pruebas propias.
- Negativas: la duplicidad aparente de estado (la caja tiene su transacción, la plataforma tiene el estado del pedido); el POS queda subordinado a la instrucción de la plataforma, y cualquier ida y vuelta de datos pasa por el adaptador con idempotencia y orden definidos.
- Mitigación: las llamadas hacia el POS controlan timeout, reintento y dead-letter; la operación de tienda nunca inventa estados, los lee de la plataforma.

## Enlaces

Seguido por ADR-002 (patrón del servicio propio) y ADR-003 (entrega confiable de eventos).
