# IA generativa: dónde entraría y con qué condiciones

Este proyecto no usa IA generativa en su implementación: el examen evalúa
diseño y ejecución sin ella en el camino crítico. Pero el caso de uso la
admite bien, y conviene tener pensados los tres criterios de entrada —costo,
latencia y datos personales— antes de que alguien la pida en una reunión.

## Dónde integraría

- **Recomendación de producto en el flujo del pedido.** El asociado que ve el
  carrito de un cliente recibe sugerencias ("con estos tres pantalones, la
  mayoría añade esta cintura"). Es el punto de más valor y el más tolerante a
  fallos: una recomendación mediocre no rompe una venta. Con el perfil del
  job (Vertex AI, RAG) la forma razonable es *retrieval* sobre el catálogo y
  histórico de compra, no generación libre sobre el precio.
- **Resumen de pedido para el asociado.** Al abrir el detalle, un párrafo que
  condense qué pidió el cliente, desde cuándo está en tal estado y qué
  transición sigue. Sobre datos estructurados que ya existen; costo de
  entrada bajo, ganancia de tiempo real en mostrador.
- **Detección de anomalías en patrones de compra.** Bandera de revisión humana
  sobre pedidos que se desvían (muchas devoluciones del mismo cliente, picos
  raros por tienda). Aquí la generativa es la capa de explicación de una
  detección estadística previa, no el detector.

## Costo

Modelos tipo Gemini en Vertex AI o los equivalentes de OpenAI se cobran por
tokens. Orden de magnitud actual (precios públicos, finales de 2025): entre
0,10 y 3 USD por millón de tokens según modelo y región; un resumen de pedido
son centésimas de fracción por llamada. La recomendación, en cambio, multiplica
por el número de vistas. El costo deja de ser irrelevante cuando la llamada va
en un bucle de vista de catálogo, no cuando va en una operación de pedido.
Regla práctica: cada llamada generativa que se justifique en el ticket promedio
de la tienda, entra; cada llamada que se dispare por navegación anónima, no.

## Latencia

Nada generativo en el camino de creación de pedido. El `POST /pedidos` con
`Idempotency-Key` termina en la transacción con el outbox; un LLM en medio
añadiría segundos a la fila de la tienda. Los tres casos de uso caben fuera
del camino crítico: el resumen se calcula en asíncrono y se cachea por
`pedidoId` y versión; la recomendación se sirve precalculada por lote (*batch*)
o con degradación a reglas simples si el modelo tarda; la anomalía corre en un
consumidor de eventos, no en la petición del asociado. La métrica de
referencia es la misma que en el resto del sistema: el presupuesto de error del
SLO del endpoint que el usuario ve.

## Datos personales

Aquí es donde esta decisión se pone seria, y donde un `prompt` mal armado
cuesta más que la cuenta mensual:

- **Anonimizar en la entrada.** El modelo no necesita nombre, correo ni
  teléfono del cliente; necesita `clienteId` opaco y el histórico agregado.
  Nada de PII directa en el `prompt`.
- **Consentimiento y finalidad.** Si la recomendación se apoya en datos del
  cliente, entra en lo que la política de privacidad del retail cubre; la
  detección de anomalías sobre comportamiento de compra suele requerir base
  legal distinta y revisión del encargado de datos antes de producción.
- **Retención y cero entrenamiento por defecto.** Verificar y activar la opción
  de no retención de entradas/salidas que ofrecen tanto Vertex como OpenAI en
  configuraciones de enterprise; los *logs* de LLM se convierten en un almacén
  de PII no previsto si se dejan abiertos.
- **Registro de decisiones, no de datos.** La salida del modelo se guarda como
  sugerencia (con su `eventId` correlacionado), no como hecho del pedido. El
  pedido lo sigue definiendo el dominio; el modelo recomienda.

El criterio con el que firmo la entrada: IA generativa donde falla hacia
abajo —recomendación, resumen, bandera— y nunca donde falla hacia arriba:
ninguna salida del modelo se convierte en condición de estado, precio o
obligación del pedido sin validación del dominio detrás.
