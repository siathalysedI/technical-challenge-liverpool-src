# Identidades mínimas. pedidos-sa es la identidad en tiempo de ejecución del
# backend y la firmante del push de Pub/Sub; pedidos-deploy-sa es la identidad
# del pipeline, a la que GitHub Actions accede por federación de workload sin
# descargar llaves. Ningún otro rol del proyecto se toca desde aquí.

resource "google_service_account" "pedidos" {
  account_id   = "pedidos-sa"
  display_name = "Runtime de pedidos-service"
  description  = "Identidad en tiempo de ejecución del backend: lee los secretos, publica los eventos del outbox y firma el push de la suscripción."
}

# Identidad sin roles para el frontend estático: el SPA no consume recursos de
# GCP y no debe arrastrar la identidad legacy del proyecto por defecto.
resource "google_service_account" "pedidos_frontend" {
  account_id   = "pedidos-frontend-sa"
  display_name = "Runtime de pedidos-frontend"
  description  = "Identidad sin permisos del frontend en nginx; solo para que Cloud Run no use la cuenta de servicio por defecto del proyecto."
}

# — Pedidos-sa: lo mínimo que necesita correr el backend. —

resource "google_project_iam_member" "pedidos_secret_accessor" {
  project = var.project_id
  role    = "roles/secretmanager.secretAccessor"
  member  = "serviceAccount:${google_service_account.pedidos.email}"
}

resource "google_project_iam_member" "pedidos_publisher" {
  project = var.project_id
  role    = "roles/pubsub.publisher"
  member  = "serviceAccount:${google_service_account.pedidos.email}"
}

# El push entra a /eventos/** con un JWT firmado por esta cuenta; sin run.invoker
# Cloud Run responde 403 y el mensaje se va al retry hasta el DLQ.
resource "google_project_iam_member" "pedidos_run_invoker" {
  project = var.project_id
  role    = "roles/run.invoker"
  member  = "serviceAccount:${google_service_account.pedidos.email}"
}

# — Rol de registro para el pipeline de CI (lectura de imágenes en dev). —

resource "google_project_iam_member" "ci_artifact_reader" {
  project = var.project_id
  role    = "roles/artifactregistry.reader"
  member  = "serviceAccount:${google_service_account.pedidos.email}"
}

# Con identidad propia, los logs del contenedor se emiten como esa cuenta: sin
# logWriter el servicio corre ciego y el canario no tiene dashboard.
resource "google_project_iam_member" "backend_logging_writer" {
  project = var.project_id
  role    = "roles/logging.logWriter"
  member  = "serviceAccount:${google_service_account.pedidos.email}"
}

resource "google_project_iam_member" "frontend_logging_writer" {
  project = var.project_id
  role    = "roles/logging.logWriter"
  member  = "serviceAccount:${google_service_account.pedidos_frontend.email}"
}

# — Workload Identity Federation: GitHub Actions sin llaves de servicio. —
# La cuenta de servicio es el ancla: el pool se la ata con
# iam.workloadIdentityUser y el repositorio del challenge es el único
# sujeto que puede pedir tokens de este emisor.

resource "google_service_account" "deploy" {
  account_id   = "pedidos-deploy-sa"
  display_name = "Pipeline de liberación (GitHub Actions)"
  description  = "Identidad que asume el workflow cd.yml mediante federación de workload para desplegar en Cloud Run."
}

resource "google_iam_workload_identity_pool" "pedidos" {
  workload_identity_pool_id = var.wif_pool_name
  display_name              = "Liverpool pedidos pipeline"
  description               = "Pool para las ejecuciones de GitHub Actions del repositorio del challenge."
  disabled                  = false
}

resource "google_iam_workload_identity_pool_provider" "github" {
  workload_identity_pool_provider_id = "github"
  display_name                       = "OpenID Connect de GitHub Actions"
  disabled                           = false
  workload_identity_pool_id          = google_iam_workload_identity_pool.pedidos.workload_identity_pool_id

  attribute_mapping = {
    "google.subject"       = "assertion.sub"
    "attribute.repository" = "assertion.repository"
  }

  # El slug org/repo del claim repository queda como atributo; la ata por
  # atributo exacto más abajo, y además se limita al dueño del repositorio para
  # que un fork con el mismo nombre no herede el acceso.
  attribute_condition = "assertion.repository_owner == \"${split("/", var.github_repository)[0]}\""

  oidc {
    # google-github-actions/auth pide el token de GitHub con la audiencia
    # apuntando a la URI del propio provider; sts.googleapis.com se conserva
    # para el flujo STS directo.
    allowed_audiences = [
      "sts.googleapis.com",
      "https://iam.googleapis.com/projects/244034368860/locations/global/workloadIdentityPools/liverpool-pedidos-wif/providers/github",
    ]
    issuer_uri = "https://token.actions.githubusercontent.com"
  }
}

resource "google_service_account_iam_member" "wif_to_deploy" {
  service_account_id = google_service_account.deploy.name
  role               = "roles/iam.workloadIdentityUser"

  # Path completo del pool + atributo repository (slug org/repo del claim).
  member = "principalSet://iam.googleapis.com/${google_iam_workload_identity_pool.pedidos.name}/attribute.repository/${var.github_repository}"
}

# — Roles del pipeline: desplegar, publicar imágenes y leer el registro. —

resource "google_project_iam_member" "deploy_run_admin" {
  project = var.project_id
  role    = "roles/run.admin"
  member  = "serviceAccount:${google_service_account.deploy.email}"
}

resource "google_project_iam_member" "deploy_registry_writer" {
  project = var.project_id
  role    = "roles/artifactregistry.writer"
  member  = "serviceAccount:${google_service_account.deploy.email}"
}

resource "google_project_iam_member" "deploy_logging_writer" {
  project = var.project_id
  role    = "roles/logging.logWriter"
  member  = "serviceAccount:${google_service_account.deploy.email}"
}

# — actAs del pipeline sobre los SAs de runtime: sin esto, run.admin basta para
#   autorizar el servicio pero gcloud rechaza el despliegue porque pedirle a Cloud
#   Run que corra con pedidos-sa/pedidos-frontend-sa exige esa delegación explícita.

resource "google_service_account_iam_member" "deploy_actas_backend" {
  service_account_id = google_service_account.pedidos.name
  role               = "roles/iam.serviceAccountUser"
  member             = "serviceAccount:${google_service_account.deploy.email}"
}

resource "google_service_account_iam_member" "deploy_actas_frontend" {
  service_account_id = google_service_account.pedidos_frontend.name
  role               = "roles/iam.serviceAccountUser"
  member             = "serviceAccount:${google_service_account.deploy.email}"
}
