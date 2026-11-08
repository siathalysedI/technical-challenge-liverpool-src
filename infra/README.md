# infra/ — Ambientes

`terraform/` declara los recursos en GCP: Cloud Run, Pub/Sub con suscripción y
cola de mensajes muertos, Artifact Registry, Secret Manager y federación de
identidad de workload para el pipeline, sin llaves de cuenta de servicio en el
repositorio. Las cuentas de servicio llevan roles mínimos y los ambientes dev y
prod usan el mismo módulo con archivos de variables distintos.

El entorno local se levanta con el `docker-compose.yml` de la raíz: Mongo en
contenedor y el emulador de Pub/Sub, detrás de los mismos puertos de salida del
servicio.

Los archivos `.tf` de `terraform/` declaran la plataforma; las decisiones están
en `docs/architecture/` y sus ADR, y la operación (dev/prod, destroy, backend
remoto) en `docs/08--OPS-PERFORMANCE/TERRAFORM.md`.
