# Terraform de la plataforma (infra/terraform/)

Declara todo el andamio de GCP del challenge: Artifact Registry, Pub/Sub con
dead-letter, Secret Manager, los dos Cloud Run y las identidades mínimas del
runtime y del pipeline. El código de aplicación no conoce nada de esto —solo
variables de entorno—, así que el mismo módulo sirve para dev y prod cambiando
únicamente el archivo de variables.

## Archivos

| archivo | qué declara |
|---|---|
| `main.tf` | proveedores, versión del core, backend de estado (local) |
| `variables.tf` | entradas: proyecto, región, nombres, escala, emisor OIDC |
| `artifact-registry.tf` | repo Docker `pedidos` en `us-central1` |
| `pubsub.tf` | tópicos `pedidos.creado` / `pedidos.estado-cambiado` / DLQ + suscripción push |
| `secret-manager.tf` | secretos `mongodb-uri` y `oidc-client-secret` |
| `network.tf` | VPC `pedidos-egress-vpc`, subred `10.20.0.0/26`, router y Cloud NAT `pedidos-nat` + IP estática `pedidos-nat-ip` |
| `cloud-run.tf` | `pedidos-service` (backend) y `pedidos-frontend` (X3) |
| `iam.tf` | `pedidos-sa` (runtime), `pedidos-frontend-sa`, `pedidos-deploy-sa` + federación de workload con GitHub Actions |
| `outputs.tf` | URLs, tópicos, valores para `WIF_PROVIDER` / `WIF_SA` |

## Reglas de diseño que conviene recordar

- **La imagen y el tráfico las gobierna el pipeline.** `cloud-run.tf` fija la
  forma del servicio pero `ignore_changes` cubre `traffic` y la imagen del
  contenedor: si un `apply` posterior revirtiera el reparto del canario de
  `cd.yml`, tiraría el rollout a mitad de ventana.
- **Secretos sin paso por el repositorio.** El backend resuelve `MONGODB_URI`
  en el arranque desde Secret Manager con su identidad
  (`env → value_source → secret_key_ref`); el valor real nunca se escribe en
  `terraform.tfvars` ni queda en el estado. La versión inicial gestionada por
  Terraform es un placeholder de dev; la de prod se añade a mano:
  `gcloud secrets versions add mongodb-uri --data-file=-` (lo mismo con
  `oidc-client-secret`, que Terraform crea vacío hasta que exista versión).
- **Roles mínimos por identidad, no por costumbre.** `pedidos-sa` solo tiene
  `secretmanager.secretAccessor`, `pubsub.publisher`, `run.invoker` (para el
  push), `artifactregistry.reader` y `logging.logWriter` (sin esto el servicio
  con identidad propia no deja logs y el canario vuela a ciegas).
  `pedidos-deploy-sa` es la identidad del pipeline por federación de workload:
  ni llaves descargadas ni JSON de servicio en GitHub Secrets; el acceso se ata
  al slug del repositorio.
- **Egreso con IP fija.** `network.tf` levanta la VPC de salida, el router y el
  Cloud NAT `pedidos-nat` sobre la IP estática `pedidos-nat-ip`; el backend la
  usa con `vpc_access` y `egress = "ALL_TRAFFIC"` para que Atlas allowlistee un
  solo `/32`. La salida `nat_egress_ip` imprime la dirección
  (`terraform output nat_egress_ip`) y es el valor que se registra en Network
  Access. Detalle en `architecture/15--INFRA-EGRESS.md`.
- **DLQ con evidencia.** `pedidos-evento-dlq` retiene 30 días y la suscripción
  muere al DLQ a los 5 intentos —los números que revisa el runbook del outbox
  (ADR-003) y el paso de observación de `cd.yml`.
- **Alertas y dashboard todavía no viven en este módulo.** La política de p95
  del SLO, sus tres compañías y el dashboard (`08--OPS-PERFORMANCE/OBSERVABILIDAD.md`)
  se crean por consola durante el examen; el HCL está documentado allí y su
  hogar natural es un `monitoring-alerts.tf` en este módulo cuando el entorno
  pase a prod. La excepción queda explícita: el resto de la plataforma sí está
  declarada aquí.

## dev y prod

Un módulo, dos archivos de variables (nunca versionar el real si trae valores
de secretos; el que se versiona es `terraform.tfvars.example`):

```bash
cd infra/terraform
cp terraform.tfvars.example dev.tfvars        # min_instances=0, placeholder de Mongo
# prod.tfvars: environment="prod", min_instances=1 (SLO p95),
#   jwt_issuer_uri=<emisor real>, mongodb_uri_initial="" (el valor entra solo
#   con `gcloud secrets versions add`)
terraform init
terraform plan  -var-file=prod.tfvars   -out=prod.tfplan
terraform apply prod.tfplan
```

El plan es el review: nada se aplica sin leerlo. Con `environment` como
variable, las etiquetas `env` distinguen los recursos de cada ambiente incluso
si algún día conviven en proyectos separados.

## Configurar el pipeline con las salidas

Después del `apply`, copiar dos valores a los variables del repositorio en
GitHub Actions (`Settings → Secrets and variables → Actions → Variables`):

```bash
terraform output wif_provider          # → WIF_PROVIDER
terraform output deploy_service_account # → WIF_SA
```

Son las dos claves que `cd.yml` usa en `google-github-actions/auth` en cada
job; sin ellas no hay despliegue y con ellas no hace falta ninguna llave.

## Destruir

Orden normal: los recursos dependen unos de otros y Terraform resuelve el grafo
solo. Aun así, dejar constancia de los pasos que duele saltarse:

```bash
cd infra/terraform
terraform plan  -var-file=dev.tfvars -destroy -out=destroy.tfplan   # leer antes de aplicar
terraform apply destroy.tfplan
```

- **El estado local es la llave del paracaídas.** `terraform.tfstate` no se
  versiona (está en `.gitignore`): sin él, los recursos quedan huérfanos y se
  cobran igual. Antes de borrar la carpeta, respaldar el estado:
  `cp terraform.tfstate /tmp/liverpool-challenge/$(date +%y%m%d%H%M%S)--tfstate.json`.
- **Secretos sobrevivientes por diseño.** `terraform destroy` borra los
  secretos de una vez; si se quiere conservarlos, eliminar del estado:
  `terraform state rm google_secret_manager_secret.mongodb_uri` antes del
  destroy.
- **Suscripción con push fallando.** Si el backend fue destruido antes que la
  suscripción, Pub/Sub reintenta sus mensajes solos hacia el DLQ; no bloquea
  el destroy, pero explica mensajes pendientes en la cola durante el postmortem.
- **Comprobar la limpieza:** `gcloud run services list --region us-central1`,
  `gcloud pubsub topics list`, `gcloud artifacts repositories list` — vacíos o
  sin los `pedidos-*` en el proyecto del examen.

## Backend remoto (pendiente para prod)

El estado local basta en dev; para prod se migra a un bucket GCS con bloqueo:

```hcl
backend "gcs" {
  bucket = "liverpool-pedidos-tfstate"
  prefix = "terraform/state"
}
```

`terraform init -migrate-state` copia el estado local y `terraform force-unlock`
existe para los bloqueos huérfanos. El bucket se crea a mano y NO se declara
aquí: declarar el estado en el estado es el error clásico que entierra el
paracaídas.

## Validación ejecutada

Con Terraform v1.17.1 y .terraform.lock.hcl`):

Con Terraform v1.17.1 y proveedor `hashicorp/google` 6.0 (pinned en
`.terraform.lock.hcl`):

```bash
terraform init -backend=false   # OK
terraform fmt -recursive        # sin salida = todo formateado
terraform validate              # "Success! The configuration is valid."
```

`terraform plan` contra la API real quedó a la espera de la sesión autenticada
del operador; el `init` completo y el `plan` con credenciales viven fuera de este
commit por política (sin credenciales en máquina de trabajo).
