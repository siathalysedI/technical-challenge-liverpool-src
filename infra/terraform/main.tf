# Terraform del challenge: proyecto, región y forma del estado.
# El estado vive en esta carpeta (terraform.tfstate) mientras el proyecto no
# tenga bucket dedicado; el cambio a GCS está documentado en
# docs/08--OPS-PERFORMANCE/TERRAFORM.md y solo toca reemplazar el bloque backend.

terraform {
  required_version = ">= 1.7, < 2.0"

  required_providers {
    google = {
      source  = "hashicorp/google"
      version = "~> 6.0"
    }
  }

  backend "local" {}
}

provider "google" {
  project = var.project_id
  region  = var.region

  default_labels = {
    equipo     = "pedidos"
    ambiente   = var.environment
    gestionado = "terraform"
  }
}
