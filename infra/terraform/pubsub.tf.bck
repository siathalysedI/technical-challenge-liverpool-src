# Eventos de integración. El relay del outbox (OutboxRelay.java) publica
# pedidos.creado y pedidos.estado-cambiado; el listener EstadoCambiadoListener
# consume por push en /eventos/estado-cambiado y, agotados los intentos, el
# mensaje cae al dead-letter pedidos-evento-dlq que revisa el runbook.

# Los tópicos no llevan descripción: la API de Pub/Sub del proveedor 5.x no la
# expone; el comentario de cada uno es suficiente.
resource "google_pubsub_topic" "pedido_creado" {
  name = "pedidos.creado"
}

resource "google_pubsub_topic" "estado_cambiado" {
  name = "pedidos.estado-cambiado"
}

# Mensajes muertos del push de pedidos.estado-cambiado.
resource "google_pubsub_topic" "evento_dlq" {
  name = "pedidos-evento-dlq"

  # 30 días: la cola es evidencia para el runbook del outbox (ADR-003); con el
  # retención por defecto de 24 h se perdería antes de la revisión humana.
  message_retention_duration = "2592000s"
}

resource "google_pubsub_subscription" "estado_cambiado_push" {
  name  = "pedidos-estado-cambiado-sub"
  topic = google_pubsub_topic.estado_cambiado.name

  # Push directo al listener. La ruta /eventos/** está fuera del filtro OIDC de
  # negocio: la autenticación la aporta el token OIDC de la suscripción, firmado
  # con la cuenta de servicio del propio servicio.
  push_config {
    push_endpoint = "${google_cloud_run_v2_service.backend.uri}/eventos/estado-cambiado"

    oidc_token {
      service_account_email = google_service_account.pedidos.email
      audience              = google_cloud_run_v2_service.backend.uri
    }
  }

  # Retry exponencial de fábrica (10 s a 600 s) durante ~22 h antes de morir al
  # DLQ, en línea con la ventana de reintentos del runbook del outbox.
  retry_policy {
    minimum_backoff = "10s"
    maximum_backoff = "600s"
  }

  dead_letter_policy {
    dead_letter_topic     = google_pubsub_topic.evento_dlq.id
    max_delivery_attempts = 5
  }
}
