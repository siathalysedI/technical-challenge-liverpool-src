# Wardley map: comercio unificado

La posición (eje vertical, de menor a mayor cercanía al cliente) se lee de abajo hacia arriba; la evolución (eje horizontal) va de la izquierda (custom-built, construido por nosotros) a la derecha (commodity, estandarizado y administrado). "Rental" marca lo que se contrata como servicio administrado en vez de construirlo.

## Componentes y su evolución

| Componente | Posición (jerarquía) | Evolución actual | Etapa destino | Justificación estratégica |
|---|---|---|---|---|
| App y sitio web | Cliente directo | Product (in-house) | Product | Son la cara comercial; se diferencian por marca y campaña, no se tercerizan. |
| Frontend de operación de pedidos | Cliente directo (operación interna) | Custom-built | Product | Pantalla para tiendas y operación; hoy artesanal, debe estandarizarse con convenciones compartidas. |
| Checkout y carrito | Necesario | Product | Product | Diferenciador moderado; los medios de pago ya son commodity, la lógica comercial es propia. |
| Servicio de pedidos (agregado, estados, eventos) | Necesario | Custom-built | Product | Fuente de verdad del negocio. El modelo importa; la infraestructura que lo sostiene, no. |
| Publicación de eventos (Pub/Sub) | Necesario | Rental | Commodity (rental) | El broker ya está resuelto por GCP; nunca se construye un bus propio. |
| Búsqueda de pedidos | Opcional | Custom-built (MongoDB con índices) | Rental (managed) si escala | Comienza con índices y paginación; si el volumen o la complejidad de filtros crece, buy. |
| Almacenamiento de pedidos (MongoDB Atlas) | Opcional | Rental | Commodity (rental) | Base administrada; el valor único está en el modelado, no en operar el motor. |
| Plataforma POS del proveedor | Opcional (tienda) | Product (buy) | Product (buy) | Compra, no construcción: la caja en tienda es un dominio maduro del proveedor; se integra, no se reemplaza. |
| Identidad y acceso (OAuth2/OIDC) | Opcional | Rental | Commodity (rental) | Estándares abiertos y proveedor administrado; el diseño de sesiones es propio, la criptografía no. |
| Notificaciones | Opcional | Custom-built (consumidor) | Product | Ligero y propio al inicio; el canal (push, correo) termina siendo rental. |
| Observabilidad (Logging, Monitoring, Trace) | Opcional | Rental | Commodity (rental) | Resuelto por la nube; el criterio propio está en SLOs y runbooks. |
| IaC y pipeline (Terraform, CI) | Opcional | Product (in-house configs) | Commodity | Terraform ya es estándar de industria; el pipeline codifica la práctica del equipo. |

## Lectura estratégica

El eje de la estrategia está en invertir donde nuestro modelo comercial aporta singularidad (el servicio de pedidos, su agregado y sus eventos) y en alquilar todo lo que ya es commodity en la nube (mensajería, identidad, datos administrados y observabilidad). La plataforma POS del proveedor es deliberadamente una compra: intentar reconstruir una caja de tienda sería gastar el mejor talento en un dominio donde no diferenciamos; su frontera se protege con un adaptador de anti-corrupción para que sus conceptos no filtren al modelo propio. La búsqueda es la pieza a vigilar: hoy se resuelve con MongoDB y es custom-built económica, pero es el candidato natural a migrar a un servicio administrado cuando los filtros o el volumen lo justifiquen; documentamos build versus buy como decisión explícita, no como accidente.
