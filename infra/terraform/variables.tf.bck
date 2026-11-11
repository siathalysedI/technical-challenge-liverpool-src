# Variables de la plataforma. Todo lo sensible llega por aquí o por Secret
# Manager; en los .tf no hay ni habrá credenciales, igual que en application.yml.

variable "project_id" {
  description = "Proyecto GCP del examen."
  type        = string
}

variable "region" {
  description = "Región única para Cloud Run, Artifact Registry y Pub/Sub (push)."
  type        = string
  default     = "us-central1"
}

variable "environment" {
  description = "Ambiente declarable: dev o prod. Se usa como etiqueta."
  type        = string
  default     = "dev"

  validation {
    condition     = contains(["dev", "prod"], var.environment)
    error_message = "environment solo puede ser dev o prod."
  }
}

variable "backend_service_name" {
  description = "Servicio Cloud Run del backend (coincide con cd.yml)."
  type        = string
  default     = "pedidos-service"
}

variable "frontend_service_name" {
  description = "Servicio Cloud Run del frontend (entrega extra X3)."
  type        = string
  default     = "pedidos-frontend"
}

variable "ar_repository" {
  description = "Nombre del repositorio Docker en Artifact Registry."
  type        = string
  default     = "pedidos"
}

variable "backend_image_tag" {
  description = "Etiqueta inicial del backend; el pipeline la reemplaza por el SHA en cada liberación."
  type        = string
  default     = "latest"
}

variable "frontend_image_tag" {
  description = "Etiqueta inicial del frontend; el pipeline la reemplaza por el SHA."
  type        = string
  default     = "latest"
}

variable "mongodb_database" {
  description = "Base de datos de Mongo que inyecta el servicio (MONGODB_DATABASE)."
  type        = string
  default     = "pedidos"
}

variable "jwt_issuer_uri" {
  description = "Emisor OIDC (JWT_ISSUER_URI). Vacío en dev: el borde queda abierto y el servicio lo advierte al arrancar."
  type        = string
  default     = ""
}

variable "min_instances" {
  description = "Instancias mínimas de cada servicio. Dev escala a cero; prod fija 1 para el SLO de latencia (docs/architecture/10--SLOS.md)."
  type        = number
  default     = 0
}

variable "max_instances" {
  description = "Instancias máximas por servicio."
  type        = number
  default     = 5
}

variable "github_repository" {
  description = "Repositorio GitHub habilitado en la federación de identidad, org/repo."
  type        = string
  default     = "siathalysedI/technical-challenge-liverpool-src"
}

variable "wif_pool_name" {
  description = "Nombre del pool de Workload Identity Federation."
  type        = string
  default     = "liverpool-pedidos-wif"
}

variable "mongodb_uri_initial" {
  description = "Versión inicial del secreto mongodb-uri. En dev basta el string local del compose; en prod se reemplaza con `gcloud secrets versions add mongodb-uri`."
  type        = string
  default     = "mongodb://localhost:27017/pedidos"
}

variable "oidc_client_secret_initial" {
  description = "Versión inicial del secreto oidc-client-secret. Vacío: el secreto se crea y el valor real entra a mano, sin pasar por el estado de Terraform."
  type        = string
  default     = ""
}
