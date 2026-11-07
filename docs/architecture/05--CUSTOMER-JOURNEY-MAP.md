# Customer journey: pedido con recogida en tienda (BOPIS)

Trayectoria del cliente que compra en la app de Liverpool y recoge en tienda. Cada etapa indica lo que el cliente hace y siente, dónde duele la experiencia y qué puede hacer la plataforma. El punto más delicado es la recepción en tienda: si el pedido no está listo cuando llega el cliente, la promesa BOPIS se rompe y es ahí donde el diseño técnico gana o pierde margen.

| Etapa | Acción del cliente | Pensamiento | Emoción | Pain point | Touchpoint | Momento crítico? | Oportunidad |
|---|---|---|---|---|---|---|---|
| 1. Descubrimiento | Navega la app o el sitio buscando producto | "¿Tiene inmediato o lo tienen en mi tienda?" | Neutra, curiosa | Precios iguales entre canal pero inventario poco claro | App, sitio web, campaña del Buen Fin | No | Mostrar disponibilidad por tienda desde el listado. |
| 2. Selección | Elige talla, cantidad y tienda de recogida | "Si pido hoy, ¿lo tengo hoy en la tarde?" | Interés con duda | No sabe el horario o el lugar exacto de la recogida | Ficha de producto, selector de tienda | No | Promesa explícita de horario y punto de entrega en tienda. |
| 3. Checkout | Carrito, datos, canal (app o web) | "¿Qué pasa si me arrepiento?" | Impaciencia | Formularios largos; recrear datos ya guardados | Checkout propio | No | Checkout en dos pasos con datos de cliente persistidos. |
| 4. Pago | Autoriza la tarjeta; el pedido pasa a Pagado | "¿Ya quedó bien el pago?" | Expectativa con algo de ansiedad | Sin señal clara de que el pago se registró | Pago en línea o cobro en caja POS | No | Confirmación de pago con referencia inmediata; reintentos seguros con idempotencia. |
| 5. Confirmación | Recibe PedidoCreado y EstadoPagado | "Ya está comprometido, listo." | Alivio | Mensajes duplicados o sin referencia legible | Notificación y correo | No | Un solo mensaje claro con número de pedido y centro de recuperación. |
| 6. Preparación | La tienda surte y avanza el pedido de En preparación a Listo para recoger | "¿Ya está listo? No quiero ir de balde." | Anticipación con preocupación | Sin visibilidad del avance hasta el final | App, servicio de pedidos | Sí: alistamiento oportuno | Estado en vivo por tienda; alerta operativa si la tienda se retrasa. |
| 7. Notificación | Recibe el aviso "Listo para recoger" | "Ya puedo ir" | Satisfacción | Mensaje sin instrucciones concretas | Notificación push, correo | No | Instrucciones de lugar, horario y número de mostrador en el mensaje. |
| 8. Recolección | Llega a la tienda y muestra su pedido en mostrador o POS | "Que no me digan que no está" | Impaciencia con miedo a la sorpresa | Colas; pedido no marcado como Listo para recoger en caja | Mostrador BOPIS, módulo POS del proveedor | Sí: el momento más crítico del recorrido | Un solo estado visible en una pantalla: el mismo para la caja física y para el canal digital. |
| 9. Entrega o cancelación | Recibe su pedido (Entregado) o cancela desde Pagado | "Todo en orden. Volvería a comprar" | Gratificación, o frustración si falla | Devoluciones lentas, un error del estado confunde al asociado | POS, interfaz de operación, notificación final | Sí: cierre de confianza | Un solo historial verdadero de estados para cliente y tienda; mensaje final de confirmación. |

```mermaid
flowchart TD
  D["1 Descubrimiento<br/>(neutra)"] --> S["2 Seleccion<br/>(interes con duda)"]
  S --> C["3 Checkout<br/>(impaciencia)"]
  C --> P["4 Pago<br/>(expectativa leve)"]
  P --> K["5 Confirmacion<br/>(alivio)"]
  K --> R["6 Preparacion en tienda<br/>(anticipacion) Momento critico"]
  R --> N["7 Notificacion listo<br/>(satisfaccion)"]
  N --> G["8 Recoleccion en tienda<br/>(impaciencia) Momento mas critico"]
  G --> E["9 Entregado<br/>(gratificacion)"]
  P -. cancelacion desde Pagado .-> X["Cancelado<br/>(frustracion a mitigar)"]
  C -. cancelacion desde Creado .-> X
```

La operación de pedidos que ven los asociados de tienda en el frontend es la contraparte digital de las etapas 6 a 9. Ahí es donde la máquina de estados del pedido, la estrategia de eventos y las alertas se ponen a prueba: si la plataforma manda la notificación a tiempo y el estado del pedido en caja es confiable, el evento sirve a la operación; si falla, la confianza en BOPIS retrocede en una sola visita del cliente.
