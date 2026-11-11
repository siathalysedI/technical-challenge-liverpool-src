# Secret Manager: la cadena de Mongo y el secreto del cliente OIDC. El valor
# real de producción no pisa el repositorio ni el estado de Terraform: la
# versión inicial de mongodb-uri es el placeholder del compose local, y el
# secreto OIDC se rellena a mano con `gcloud secrets versions add`.

resource "google_secret_manager_secret" "mongodb_uri" {
  secret_id = "mongodb-uri"

  labels = {
    consumidor = var.backend_service_name
  }

  replication {
    auto {}
  }
}

resource "google_secret_manager_secret_version" "mongodb_uri" {
  count = var.mongodb_uri_initial == "" ? 0 : 1

  secret      = google_secret_manager_secret.mongodb_uri.id
  secret_data = var.mongodb_uri_initial
}

resource "google_secret_manager_secret" "oidc_client_secret" {
  secret_id = "oidc-client-secret"

  labels = {
    consumidor = var.backend_service_name
  }

  replication {
    auto {}
  }
}

resource "google_secret_manager_secret_version" "oidc_client_secret" {
  count = var.oidc_client_secret_initial == "" ? 0 : 1

  secret      = google_secret_manager_secret.oidc_client_secret.id
  secret_data = var.oidc_client_secret_initial
}

# El acceso de la cuenta de servicio se declara en iam.tf junto con los demás
# roles mínimos; aquí solo se deja constancia del borde de rotación.
