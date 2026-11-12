# Guía: Container Scanning en Artifact Registry

## Qué es
Escaneo automático de vulnerabilidades (CVE) en imágenes Docker al hacer push al repo.
Usa **Container Analysis API** + **Container Scanning API**.

## Cuánto cuesta
- **$0.10 por imagen escaneada** (primeros 100 GB/mes gratis)
- En tu caso: ~290 imágenes/mes = **~$29 USD/mes**
- Se cobra aunque no haya vulnerabilidades

## Cuándo APLICA (PROD)
✅ Imágenes que corren en producción con datos reales
✅ Requisitos de compliance (PCI, SOC2, ISO27001)
✅ Políticas de seguridad de la empresa

## Cuándo NO aplica (DEV/TEST)
❌ Ambientes de desarrollo/pruebas
❌ Imágenes efímeras de canario/feature branches
❌ Cuando el costo no justifica el valor (como en este challenge)

## Cómo configurar (Terraform - POR REPO)
```hcl
resource "google_artifact_registry_repository" "pedidos" {
  # ...
  vulnerability_scanning_config {
    enablement_config = "DISABLED"  # o "INHERITED"
  }
}
```
Valores:
- `DISABLED` = nunca escanea este repo
- `INHERITED` = hereda política de organización/carpeta/proyecto

## Cómo configurar (gcloud - MANUAL)
```bash
# Solo este repo
gcloud artifacts repositories update pedidos \
  --location=us-central1 \
  --vulnerability-scanning=DISABLED

# Ver estado
gcloud artifacts repositories describe pedidos --location=us-central1
```

## Cómo DESACTIVAR globalmente (NO recomendado salvo emergencia)
```bash
# Apaga la API para TODO el proyecto
gcloud services disable containerscanning.googleapis.com
# O via Terraform:
resource "google_project_service" "container_scanning" {
  service = "containerscanning.googleapis.com"
  disable_on_destroy = true
}
```
⚠️ Afecta TODOS los repos. Solo para emergencias.

## Por qué lo quitamos en este challenge
1. **Ambiente de desarrollo** (no prod real)
2. **Costo $29/mes** injustificado para challenge técnico
3. **Terraform lo gestiona** por repo (reversible, auditable)
4. **Documentado** para el panel: se puede reactivar en prod real

## Reactivar en producción real
```hcl
vulnerability_scanning_config {
  enablement_config = "INHERITED"  # o "ENABLED" si no hay política org
}
```
`terraform apply` → se activa en minutos.
