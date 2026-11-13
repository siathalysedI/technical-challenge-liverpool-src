# Los dos servicios Cloud Run (v2). Terraform los crea con la config fija
# (escala, secreto inyectado, perfil cloud); la imagen y el reparto de tráfico
# los gobierna el pipeline de cd.yml: ignore_changes evita que un `apply`
# posterior revierta la revisión viva del canario.

locals {
  # En Artifact Registry el atributo exportado `name` es la URL del repositorio.
  backend_image  = "us-central1-docker.pkg.dev/liverpool-princ-eng-exam/pedidos/backend:${var.backend_image_tag}"
  frontend_image = "us-central1-docker.pkg.dev/liverpool-princ-eng-exam/pedidos/frontend:${var.frontend_image_tag}"
}

resource "google_cloud_run_v2_service" "backend" {
  name     = var.backend_service_name
  location = var.region
  ingress  = "INGRESS_TRAFFIC_ALL"

  template {
    # El push de la suscripción entra con esta identidad y el runtime lee el
    # secreto de Mongo con ella: misma cuenta para las dos entradas (iam.tf).
    service_account       = google_service_account.pedidos.email
    execution_environment = "EXECUTION_ENVIRONMENT_GEN2"

    scaling {
      min_instance_count = var.min_instances
      max_instance_count = var.max_instances
    }

    # Todo el egreso (Atlas incluido) viaja por la VPC y sale por la IP
    # estática del NAT (network.tf); es la única IP que conoce Atlas.
    vpc_access {
      egress = "ALL_TRAFFIC"

      network_interfaces {
        network    = google_compute_network.pedidos_egress.id
        subnetwork = google_compute_subnetwork.pedidos_egress.id
      }
    }

    containers {
      image = local.backend_image

      resources {
        limits = {
          cpu    = "1"
          memory = "1Gi"
        }
      }

      startup_probe {
        http_get {
          path = "/actuator/health/liveness"
          port = 8080
        }
        initial_delay_seconds = 10
        period_seconds        = 10
        timeout_seconds       = 5
        failure_threshold     = 24
      }

      env {
        name  = "SPRING_PROFILES_ACTIVE"
        value = "cloud"
      }

      env {
        name  = "PUBSUB_PROJECT_ID"
        value = var.project_id
      }

      env {
        name  = "MONGODB_DATABASE"
        value = var.mongodb_database
      }

      env {
        name  = "JWT_ISSUER_URI"
        value = var.jwt_issuer_uri
      }

      # La cadena de Mongo se resuelve en el arranque desde Secret Manager con
      # la identidad del servicio (secretAccessor en iam.tf): el valor nunca
      # pisa el repositorio ni el estado de Terraform.
      env {
        name = "MONGODB_URI"

        value_source {
          secret_key_ref {
            secret  = google_secret_manager_secret.mongodb_uri.secret_id
            version = "latest"
          }
        }
      }
    }
  }

  traffic {
    type    = "TRAFFIC_TARGET_ALLOCATION_TYPE_LATEST"
    percent = 100
  }

  lifecycle {
    # cd.yml despliega con gcloud (imagen por SHA, etiqueta de canario,
    # percentajes); Terraform solo administra la forma del servicio.
    ignore_changes = [
      traffic,
      template[0].containers[0].image,
    ]
  }
}

# X3: el SPA servido por nginx. No necesita identidad de GCP: llama al backend
# por su URL pública con el token del usuario.
resource "google_cloud_run_v2_service" "frontend" {
  name     = var.frontend_service_name
  location = var.region
  ingress  = "INGRESS_TRAFFIC_ALL"

  template {
    service_account       = google_service_account.pedidos_frontend.email
    execution_environment = "EXECUTION_ENVIRONMENT_GEN2"

    scaling {
      min_instance_count = var.min_instances
      max_instance_count = var.max_instances
    }

    containers {
      image = local.frontend_image

      resources {
        limits = {
          cpu    = "1"
          memory = "512Mi"
        }
      }
    }
  }

  traffic {
    type    = "TRAFFIC_TARGET_ALLOCATION_TYPE_LATEST"
    percent = 100
  }

  lifecycle {
    ignore_changes = [
      traffic,
      template[0].containers[0].image,
    ]
  }
}
