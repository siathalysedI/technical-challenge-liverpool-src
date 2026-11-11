# Un solo repositorio Docker para las dos imágenes del sistema (backend y
# frontend), en la misma región que Cloud Run para que el pull no cruce regiones.

resource "google_artifact_registry_repository" "pedidos" {
  location      = var.region
  repository_id = var.ar_repository
  format        = "DOCKER"
  description   = "Imágenes del servicio de pedidos (backend y frontend)."

  # Sin limpieza automática: el canario puede retroceder a una revisión vieja y
  # su imagen tiene que seguir existiendo. La depuración de tags es decisión del
  # owner, no del pipeline (docs/08--OPS-PERFORMANCE/TERRAFORM.md).
}
