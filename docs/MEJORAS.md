# Mejoras futuras

Lista priorizada de mejoras que este diseño permite sin pelearte con la
arquitectura: cada una tiene un punto de extensión natural ya dejado a la
vista. El criterio de prioridad fue valor por semana de trabajo.

## 1. Helm charts para el despliegue

Hoy la plataforma se declara con Terraform y la imagen se despliega a Cloud
Run por pipeline. Para un equipo con varios servicios, un chart por servicio
libera al pipeline de conocer recursos de infraestructura y da rollback por
`helm rollback` con valores por ambiente. Terraform sigue dueño del cluster,
las redes y los permisos; Helm pasa a dueño del release. No sustituye a
Terraform: divide responsabilidades.

## 2. Sanitización de librerías del backend

`spring-boot-starter-web`, `data-mongodb`, `security`, `pubsub` y el resto del
árbol traen más de lo que este servicio usa. Recortar con
`mvn dependency:analyze` y excluir los transitorios muertos baja la superficie
de CVEs del scan, el tamaño de la capa de la imagen y el arranque en frío de
Cloud Run — que es el cuello de botella ya diagnosticado en la prueba de
carga. Ganancia directa de latencia p95 en temporada alta sin tocar código.

## 3. Optimización del frontend

- *Code splitting* por ruta: `React.lazy` en la vista de detalle, que hoy viaja
  con la lista.
- Presupuesto de bundle en el pipeline (`size-limit` o similar): el build falla
  si el JS inicial pasa del umbral, para que la deriva no se note en producción.
- Paginación por cursor en la lista si el volumen de pedidos por tienda crece
  más allá del offset actual.

## 4. Pruebas de contrato automatizadas

Hoy el contrato se protege de dos formas: los tipos del frontend se regeneran
desde el OpenAPI y cualquier deriva rompe el build, y `ContractValidationIT`
valida las respuestas contra el esquema. Lo que falta es el lado del
consumidor de eventos: Pact o Spring Cloud Contract contra `EstadoCambiado`,
para que un cambio incompatible en el AsyncAPI falle en CI antes de que el
descargador de tienda se entere en producción.

## 5. Ambientes dev/prod con el mismo Terraform

El patrón ya está documentado en `docs/08--OPS-PERFORMANCE/TERRAFORM.md`:
un solo módulo, `envs/dev.tfvars` y `envs/prod.tfvars`, estado por ambiente.
Falta aterrizarlo con los dos proyectos separados, mínimos de instancia
distintos (1 en dev, 2 en prod) y secretos por ambiente en Secret Manager,
para que una prueba de carga no toque la configuración del entorno real.

## 6. Canary con verificación automática de métricas

La división de tráfico 10/50/100 ya está implementada en el pipeline, con
ventanas de observación fijas. La mejora es cambiar las ventanas ciegas por
consultas a Cloud Monitoring: si el p95 o la tasa de errores de la revisión
nueva se salen del presupuesto de error durante la ventana, el pipeline revierte
solo, sin esperar a que alguien revise el panel.

## 7. Dashboard de operaciones y segunda alerta

El runbook cubre la alerta de 5xx. Lo que sigue: un panel en Cloud Monitoring
con latencia p95 por endpoint, errores, retraso de suscripción de Pub/Sub y
entradas pendientes del outbox, más una segunda alerta sobre el dead-letter
`pedidos-evento-dlq`. Con eso el retraso de eventos —deuda conocida— deja de
depender de revisión manual. Va en `infra/terraform/monitoring.tf` cuando exista.

## 8. Micro-frontends por equipo

Si el frontend de operación crece con más equipos (pedidos, devoluciones,
inventario), dividir por funcionalidad con Module Federation o rutas montadas
por paquetes separados permite desplegar cada equipo su trozo sin esperar al
resto. Para un solo equipo hoy es prematuro: la estructura `features/` ya deja
la frontera trazada cuando llegue el momento.
