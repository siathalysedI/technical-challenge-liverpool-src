# Salidas para el pipeline y para el runbook: las URLs de los servicios, la
# ruta del registro (la usa cd.yml como BACKEND_IMAGE sin el tag) y los
# identificadores que se pegan como secrets de GitHub Actions.

output "backend_url" {
  description = "URL base del API (pedidos-service)."
  value       = google_cloud_run_v2_service.backend.uri
}

output "frontend_url" {
  description = "URL del SPA (pedidos-frontend)."
  value       = google_cloud_run_v2_service.frontend.uri
}

output "ar_repository_url" {
  description = "Ruta del repositorio Docker en Artifact Registry."
  value       = google_artifact_registry_repository.pedidos.name
}

output "topic_pedido_creado" {
  description = "Tópico de creación de pedido."
  value       = google_pubsub_topic.pedido_creado.name
}

output "topic_estado_cambiado" {
  description = "Tópico de cambios de estado."
  value       = google_pubsub_topic.estado_cambiado.name
}

output "topic_dlq" {
  description = "Cola de mensajes muertos."
  value       = google_pubsub_topic.evento_dlq.name
}

output "subscription_estado_cambiado" {
  description = "Suscripción push del listener."
  value       = google_pubsub_subscription.estado_cambiado_push.name
}

output "backend_service_account" {
  description = "Cuenta de servicio en tiempo de ejecución del backend."
  value       = google_service_account.pedidos.email
}

output "deploy_service_account" {
  description = "Valor para la variable WIF_SA del repositorio en GitHub Actions."
  value       = google_service_account.deploy.email
}

output "wif_provider" {
  description = "Valor para la variable WIF_PROVIDER del repositorio en GitHub Actions."
  value       = google_iam_workload_identity_pool_provider.github.name
}

output "secret_mongodb_uri" {
  description = "Nombre relativo del secreto de la cadena de Mongo."
  value       = google_secret_manager_secret.mongodb_uri.name
}

output "secret_oidc_client_secret" {
  description = "Nombre relativo del secreto del cliente OIDC."
  value       = google_secret_manager_secret.oidc_client_secret.name
}

output "nat_egress_ip" {
  description = "IP externa por la que egressa el backend; es la que se allowlistea en Atlas."
  value       = google_compute_address.pedidos_nat.address
}
