# Pipeline de CI/CD — servicio de pedidos

Dos trabajos de GitHub Actions: `ci.yml` valida y produce imágenes; `cd.yml` libera en
Cloud Run con división de tráfico. Ninguno guarda credenciales: la autenticación contra
GCP es federada (Workload Identity Federation). El ítem 22 del examen pide Terraform y
pipeline; los ítems 48, 49, 50, 60 y 63 se resuelven aquí y en `infra/terraform/` (S9).

## 1. Qué corre, en qué orden y qué rompe el build

| Etapa | Comando | Qué se cae si falla | Gate |
|---|---|---|---|
| Backend — compilar, probar y cobertura | `./mvnw -B verify` | unitarias de dominio y ArchUnit, IT con Testcontainers (Mongo y emulador de Pub/Sub), pruebas de contrato, y `jacoco:check` con ≥80 % de líneas del dominio | bloqueante |
| Frontend — deriva de contrato | `npm run gen:api && git diff --exit-code -- src/api/schema.d.ts` | los tipos committed ya no coinciden con `docs/03--CONTRATOS/openapi.yaml` | bloqueante |
| Frontend — tipos y build | `npm run build` (`tsc --noEmit && vite build`) | cualquier `any` implícito o tipo roto | bloqueante |
| Frontend — componentes y hooks | `npm run test` (Vitest + Testing Library) | estado de carga, 409, doble envío | bloqueante |
| Imágenes a Artifact Registry | `docker build` + `docker push` por SHA | falta `WIF_PROVIDER`/`WIF_SA`/`API_BASE_URL`, o el push no pasa | bloqueante (solo en push a master) |
| Despliegue sin tráfico + sonda | `gcloud run deploy --no-traffic --tag` + sonda a la URL de la etiqueta | la revisión nueva no arranca o el borde no contesta | bloqueante |
| Canario 10 % → ventana → 50 % → ventana | `gcloud run services update-traffic --to-tags` | la sonda del cierre de ventana ve 5xx o no conecta | bloqueante |
| Promoción a 100 % | `update-traffic --to-revisions=…=100` | requiere la aprobación del ambiente `produccion` | control humano |
| Retroceso | `update-traffic --to-revisions=PREVIA=100` | corre cuando falla cualquier paso anterior | automático |

```mermaid
flowchart LR
  subgraph CI["ci.yml"]
    A[backend: mvnw -B verify<br/>unit + IT + contrato + jacoco 80%] --> C[imagenes]
    B[frontend: gen:api + tsc + vite + vitest] --> C
    C -->|push master| D[AR: backend:SHA<br/>frontend:SHA]
  end
  subgraph CD["cd.yml"]
    D --> E[deploy --no-traffic --tag] --> F[sonda URL etiqueta] --> G[10%] --> H[30 min] --> I[50%] --> J[30 min] --> K[100%<br/>aprobación]
    G & I & K -.falla.-> L[retroceso: PREVIA=100]
  end
```

Las PR se validan sin publicar nada: el job `imagenes` está condicionado a
`github.event_name == 'push'`. Un fork sin acceso al pool federado no puede subir
imágenes, y no hace falta que pueda.

## 2. Imágenes

`backend/Dockerfile` — dos etapas: `maven:3.9.9-eclipse-temurin-17` para empaquetar y
`eclipse-temurin:17-jre-alpine` para correr. La versión de Maven es la misma que fija
`backend/.mvn/wrapper/maven-wrapper.properties`, así que el build del contenedor
resuelve los mismos artefactos que el build a mano. Primero se copia solo el `pom.xml`
con `.mvn/` y se baja el árbol de dependencias (`dependency:go-offline`), de modo que la
capa se reutiliza mientras no cambien los artefactos declarados. Las pruebas **no**
corren dentro del build de la imagen: ya corrieron en CI con su gate; repetirlas ahí
solo sumaría minutos y dos criterios de verdad distintos. El runtime corre sin privilegios
y dimensiona el heap contra la memoria del contenedor (`MaxRAMPercentage=75`, sobre
512Mi–1Gi recomendados) con `+ExitOnOutOfMemoryError` para que ante un OOM Cloud Run
levante otra instancia en vez de mantener un proceso zombi.

`frontend/Dockerfile` — `node:22-alpine` construye el bundle estático y `nginx:1.27-alpine`
lo sirve. `VITE_API_BASE` se fija al construir (Vite lo mete en el bundle, no en runtime),
por eso el pipeline la pasa por `--build-arg` con la URL del servicio desplegado; el valor
por defecto del `ARG` es `http://localhost:8080`, que solo sirve para levantar la imagen a
mano contra el backend local. El `nginx.conf` que se copia atiende en 8080 (el `PORT` que
Cloud Run asigna por defecto), hace *fallback* de SPA y cachea largo los assets con hash
de Vite mientras el `index.html` va con `no-cache`, para que una liberación nueva se vea
al recargar. La ruta `/healthz` del `nginx.conf` responde 200 sin credenciales: por ahí se
sondearía el panel cuando S9 lo despliegue.

Ambos contextos llevan `.dockerignore` para que `target/` y `node_modules/` no entren en
la imagen ni arruinen la caché de capas.

## 3. Artifact Registry

El proyecto todavía no tiene repositorio Docker: se da de alta una vez, y desde S9 queda
declarado en `infra/terraform/artifact-registry.tf`.

```bash
export PATH=/opt/homebrew/bin:$PATH
gcloud artifacts repositories create pedidos \
  --repository-format=docker --location=us-central1 \
  --project=liverpool-princ-eng-exam --description="Imágenes del challenge de pedidos"
```

Las imágenes se publican como
`us-central1-docker.pkg.dev/liverpool-princ-eng-exam/pedidos/{backend,frontend}:<SHA>`.
Por SHA y no por `latest`: la etiqueta es inmutable por commit, el despliegue referencia
exactamente lo que se validó, y el retroceso no depende de qué había en `latest` ayer. El
job `imagenes` imprime el digest de cada imagen empujada en el resumen del trabajo, que
es el identificador con el que se promueve de ambiente (una vez probada, la misma imagen).

## 4. Autenticación contra GCP: Workload Identity Federation

**Decisión:** OIDC federado, sin llaves de cuenta de servicio. El job pide un token al
proveedor OIDC de GitHub (`permissions: id-token: write`), Google lo verifica contra el
pool federado y lo intercambia por credenciales de corta vida a nombre de una cuenta de
servicio. Lo que se guarda en el repositorio son dos identificadores públicos (el nombre
del pool y el correo de la cuenta de servicio), ninguna credencial.

**Alternativa descartada:** la clásica es subir la llave JSON de la cuenta de servicio a
GitHub Secrets. Trae un secreto de vida larga fuera de GCP, hay que rotarlo a mano, se
filtra en logs o en un `echo` del workflow con facilidad, y su revocación es global:
mientras la llave exista, cualquiera con ese texto puede desplegar. El propio enunciado
del examen y las reglas del repo prohíben credenciales en el código; la federación evita
tener que esconderlas, que es una respuesta mejor que esconderlas bien.

**Montaje (una sola vez, desde la máquina con `gcloud` autenticado):**

```bash
PROJECT=liverpool-princ-eng-exam          # número: 244034368860
POOL=liverpool-pedidos-pool
SA=pedidos-deployer

gcloud iam workload-identity-pools create "$POOL" --project="$PROJECT" \
  --location=global --display-name="GitHub Actions de pedidos"

gcloud iam workload-identity-pools create-identity-provider github \
  --suite="$POOL" --location=global --display-name="GitHub" \
  --issuer-uri="https://token.actions.githubusercontent.com" \
  --attribute-mapping="google.subject=assertion.sub,attribute.repository=assertion.repository,attribute.ref=assertion.ref,attribute.repository_owner=assertion.repository_owner" \
  --attribute-condition="assertion.repository_owner == '<dueno-de-la-organizacion>'"

gcloud iam service-accounts create "$SA" --project="$PROJECT" \
  --display-name="Desplegador del pipeline de pedidos"

gcloud iam service-accounts add-iam-policy-binding \
  "$SA@$PROJECT.iam.gserviceaccount.com" --project="$PROJECT" \
  --role=roles/iam.workloadIdentityUser \
  --member="principalSet://iam.googleapis.com/projects/244034368860/locations/global/pools/$POOL/attribute.repository/<org>/technical-challenge-liverpool-src"
```

La condición `repository_owner` y el binding por `attribute.repository` acotan quién puede
usar el pool: otro repositorio, o un fork, no obtiene credenciales aunque conozca el nombre
del pool. Los roles del desplegador son los mínimos que necesita el pipeline, ni uno más:

| Rol | Sobre | Para qué |
|---|---|---|
| `roles/artifactregistry.writer` | el repositorio `pedidos` | empujar las dos imágenes |
| `roles/run.admin` | el servicio `pedidos-service` | crear revisiones y mover tráfico |
| `roles/iam.serviceAccountUser` | la cuenta de servicio *runtime* | que Cloud Run ejecute el servicio con su identidad, no con la del pipeline |

Variables del repositorio (Settings → Secrets and variables → Actions → Variables, no
son secrets): `WIF_PROVIDER` = `projects/244034368860/locations/global/workloadIdentityPools/liverpool-pedidos-pool/providers/github`, `WIF_SA` = el correo de la cuenta de servicio, `API_BASE_URL` = la URL pública del servicio. El primer paso del job `imagenes` falla si alguna falta, en lugar de dejar pasar una imagen construida con la API apuntando a otro lado.

## 5. Corrida roja: el gate de cobertura se cae de verdad

Un gate que no se ha visto fallar es un gate a medias (criterio anti falso verde de
`docs/architecture/11--ESTRATEGIA-PRUEBAS.md`). Se ejecutó localmente sobre el build ya
compilado, subiendo el umbral del dominio de 0.80 a 1.00 y revirtiendo después.

Verde, con el umbral que está en el repositorio:

```
$ cd backend && ./mvnw -B verify -DskipTests
[INFO] --- jacoco:0.8.16:check (gate-dominio) @ pedidos-service ---
[INFO] Analyzed bundle 'pedidos-service' with 9 classes
[INFO] All coverage checks have been met.
[INFO] BUILD SUCCESS            # exit 0
```

Roja, con el umbral forzado a 1.00 (`git diff --stat` mostraba `1 file changed, 1 insertion(+), 1 deletion(-)`):

```
$ cd backend && ./mvnw -B verify -DskipTests
[INFO] --- jacoco:0.8.16:check (gate-dominio) @ pedidos-service ---
[WARNING] Rule violated for bundle pedidos-service: lines covered ratio is 0.95, but expected minimum is 1.00
[ERROR] Failed to execute goal org.jacoco:jacoco-maven-plugin:0.8.16:check (gate-dominio)
        on project pedidos-service: Coverage checks have not been met. See log for details.
[INFO] BUILD FAILURE            # exit 1
```

El mismo `jacoco:check` con el mismo dato: pasa con 0.80, revienta con 1.00. Eso prueba el
cableado del gate (fase `verify`, `includes` del paquete del dominio, `haltOnFailure`
activo) y no la cobertura en sí, que es 95.1 % de líneas medidas sobre 9 clases del
dominio. El repo quedó revertido a 0.80 (`grep -n minimum backend/pom.xml` → línea 154) y
`git status --porcelain` sin cambios en `pom.xml`. Los dos registros completos quedaron
en el directorio temporal del operador, con sus hashes, para cotejo:

```
fb53336b2cdc6499a0e07976ab255e286f0b7a52eac1efdee2c8ac1d1152423f  verde.log   (52 lineas)
99ce855496afadf34d3f489919b3a4ca8febc9e2e863cc997f8269ff0a377d81  roja.log    (57 lineas)
```

En GitHub la corrida roja es la misma idea con otro disparador: se abre una PR con un
cambio que baje la cobertura del dominio por debajo de 80 % (o un test marcado como
`@Disabled` que deje líneas sin cubrir) y se captura el paso `Compilar, probar y cerrar el
gate de cobertura` en rojo, con el `Rule violated for bundle pedidos-service` en el log.

## 6. Liberación canario en el pipeline

La estrategia completa (criterios, ventanas, por qué no hay revert de schema) está en
`docs/architecture/12--ESTRATEGIA-LIBERACION.md`. Aquí va cómo se ejecuta en `cd.yml`.

| Paso | Comando | Qué se gana |
|---|---|---|
| Desplegar sin tráfico | `gcloud run deploy … --no-traffic --tag=rev-<SHA>` | la revisión existe y es alcanzable sin tocar al cliente |
| Sonda por la URL de etiqueta | `curl` a `https://rev-<SHA>---pedidos-service-xxx.a.run.app/pedidos` | comprueba que el contenedor arrancó **antes** de darle a un cliente real |
| 10 % | `update-traffic --to-tags=rev-<SHA>=10` | el resto lo sirve la revisión anterior, automáticamente |
| Ventana de 30 min | `sleep 1800` + sonda al cierre | tiempo de muestra sobre tráfico real de tienda |
| 50 % | `update-traffic --to-tags=rev-<SHA>=50` | segunda ventana, ya con exposición media |
| 100 % | job `promocion`, con `environment: produccion` | la promoción queda registrada como decisión aprobada por una persona |
| Retroceso | job `retroceso` con `if: failure()` | `--to-revisions=PREVIA=100`, operación de segundos |

Sobre la sonda: se pide la URL de la etiqueta **sin credenciales**. El filtro de seguridad
del servicio contesta 401 con `application/problem+json` cuando no hay JWT válido, y eso ya
vale como prueba de vida: hubo arranque de JVM, hay cadena de filtros montada y hay ruta.
Se aceptan 2xx, 401 y 403; un 5xx o un timeout corta la escalera. Lo que la sonda **no**
demuestra es que el negocio funcione bajo tráfico real (no ejercita Mongo ni publica
eventos): eso lo cubren las métricas de la ventana y las alertas de S10, y es la razón de
que el salto a 100 % esté mediatizado por una persona mirando el panel contra los criterios
de 12--ESTRATEGIA-LIBERACION.md (5xx < 1 % sostenido, p95 dentro del SLO, pendientes de
outbox sin crecimiento, dead-letter estable). Si esa aprobación se rechaza, la promoción no
ejecuta su comando y el tráfico queda donde estaba (50/50): en ese caso el retroceso se hace
a mano con el comando de la sección 7.

La escalera entera dura ~65 minutos de reloj. Es caro en minutos de runner y es el precio
de no sacar una liberación a ciegas un viernes por la tarde.

**Congelamiento de temporada alta.** El primer paso de `cd.yml` detiene cualquier push
entre el 13 y el 17 de noviembre (Buen Fin) y entre el 20 de diciembre y el 6 de enero.
La lógica se probó a mano con `HOY` fijado, sin esperar a estar en esas fechas:

| `HOY` | resultado esperado | obtenido |
|---|---|---|
| 11-07, 11-12, 11-18, 12-19, 01-07, 06-15 | pasa | `congelada=no, se continúa` (exit 0) |
| 11-13, 11-17, 12-20, 01-06 | bloqueado | `cae en ventana congelada` (exit 1) |
| 11-15 con `EVENTO=workflow_dispatch` | pasa (corrección justificada) | exit 0 |

Los bordes son intencionales: el 12 y el 18 no están congelados, el 13 y el 17 sí; el 19
de diciembre pasa y el 20 ya no.

**Detalles que importan.** El tag se forma con el SHA completo porque Cloud Run pide
minúsculas y menos de 63 caracteres. La revisión anterior se lee del `status.traffic` del
servicio filtrando las entradas **sin** `tag` (las etiquetadas van al 0 % y no son destino
de retroceso). Si no hay previa —primer despliegue— el paso la reporta vacía y el job de
retroceso no se dispara, porque no hay a dónde volver. Promover con `--to-revisions` en vez
de `--to-tags=…=100` suelta la etiqueta de canario: las etiquetas con tráfico mantienen
instancias mínimas y cobran.

**Con Terraform (S9).** El servicio lo declara `cloud-run.tf`, así que el pipeline debe
cambiar solo la imagen y Terraform debe ignorar ese campo (`lifecycle.ignore_changes` sobre
`template.spec.containers[0].image`); si no, cada `apply` se pelea con cada despliegue. Las
variables de entorno y los secretos los pone Terraform: el pipeline no toca `--update-env-vars`
ni `--set-secrets`, porque `gcloud run deploy` conserva el resto de la configuración y una
 segunda fuente de verdad para lo mismo siempre termina en deriva.

## 7. La misma secuencia a mano (paridad con el pipeline)

El pipeline no hace nada que no se pueda reproducir en una terminal con `gcloud`
autenticado (R16: script y procedimiento manual existen juntos).

```bash
export PATH=/opt/homebrew/bin:$PATH
PROJECT=liverpool-princ-eng-exam; REGION=us-central1; SERVICE=pedidos-service
IMG=us-central1-docker.pkg.dev/$PROJECT/pedidos/backend
SHA=$(git rev-parse HEAD); TAG=rev-$SHA

# 1. validar como lo hace CI
(cd backend && ./mvnw -B verify) && (cd frontend && npm ci && npm run gen:api && npm run build && npm run test)

# 2. imagen y publicacion
gcloud auth configure-docker us-central1-docker.pkg.dev --quiet
docker build -t "$IMG:$SHA" backend && docker push "$IMG:$SHA"

# 3. revision nueva sin trafico, y su URL de etiqueta para sondearla
gcloud run deploy "$SERVICE" --image="$IMG:$SHA" --region="$REGION" --platform=managed --no-traffic --tag="$TAG"
gcloud run services describe "$SERVICE" --region="$REGION" --format=json \
  | jq -r --arg t "$TAG" '.status.traffic[] | select(.tag==$t) | "\(.revisionName) \(.url)"'

# 4. escalera de trafico
gcloud run services update-traffic "$SERVICE" --region="$REGION" --to-tags="$TAG=10"
#   ... 30 minutos de ventana: panel de Cloud Run y alertas
gcloud run services update-traffic "$SERVICE" --region="$REGION" --to-tags="$TAG=50"
#   ... segunda ventana
PREVIA=<revision que aparecia en el paso 3 sin etiqueta>
gcloud run services update-traffic "$SERVICE" --region="$REGION" --to-revisions="$PREVIA=100"   # retroceso

# 5. limpiar etiquetas viejas de una liberación anterior
gcloud run services update-traffic "$SERVICE" --region="$REGION" --remove-tags="$TAG"
```

**Testcontainers bajo podman en macOS (ryuk).** El contenedor de recolección de recursos
(ryuk) no arranca bajo podman: la API intenta montar el socket de la máquina y devuelve
`500: operation not supported`. El fallo se propaga — Testcontainers interpreta que no hay
Docker utilizable y **salta en silencio las 16 IT**, y el build termina `BUILD SUCCESS` con
todo el frente de integración sin ejercitar. Es un verde que no demuestra nada, así que la
corrida local de validación se hace desactivando el reaper:

```bash
export TESTCONTAINERS_RYUK_DISABLED=true
cd backend && ./mvnw -B verify
```

El criterio para distinguir un verde real: en el bloque de failsafe tienen que aparecer
`Tests run: 16, Failures: 0, Errors: 0, Skipped: 0`; si figura `Skipped: 16` la corrida no
contó. En GitHub Actions esta variable no hace falta: ahí ryuk corre contra el daemon de
Docker del runner. Sin ryuk la limpieza de contenedores queda en manos de quien corre la
prueba: al terminar, `podman container prune -f` retira los mongo y emuladores huérfanos.

## 8. Qué no se ejercitó aquí

- Ninguna corrida real en GitHub Actions ni en GCP: en esta máquina no hay runner ni
  credenciales, y el challenge no se despliega hasta S9. Se validó la sintaxis YAML de
  ambos workflows, la sintaxis bash de todos los `run:`, la lógica de congelamiento con
  fechas forzadas y las expresiones `jq` contra respuestas de `describe` simuladas.
- `docker build` no se corrió localmente (no hay daemon): los Dockerfiles se revisaron
  contra el `pom`, el `package.json` y el nombre real del artefacto
  (`target/pedidos-service-0.1.0-SNAPSHOT.jar`), y la corrida de imagen es el primer
  punto de verificación real en CI.
- La corrida roja se hizo con `-DskipTests` sobre el `jacoco.exec` ya generado, porque las
  IT piden Docker y aquí no hay runtime de contenedores. En CI el `verify` completo corre
  surefire, failsafe y el gate en cadena.

## 9. Referencias

- GitHub — Configuring OpenID Connect in Google Cloud Platform:
  https://docs.github.com/actions/deployment/security-hardening-your-deployments/configuring-openid-connect-in-google-cloud-platform
- Google Cloud — Configure Workload Identity Federation with deployment pipelines:
  https://docs.cloud.google.com/iam/docs/workload-identity-federation-with-deployment-pipelines
- Google Cloud blog — Enabling keyless authentication from GitHub Actions:
  https://cloud.google.com/blog/products/identity-security/enabling-keyless-authentication-from-github-actions
- Cloud Run — Rollbacks, gradual rollouts and traffic migration (`--no-traffic --tag`,
  URL de etiqueta, `--to-tags`, `--remove-tags`):
  https://docs.cloud.google.com/run/docs/rollouts-rollbacks-traffic-migration
- Cloud Run — Configure tags for services: https://docs.cloud.google.com/run/docs/configuring/tags
- Artifact Registry — Push and pull images (`gcloud artifacts repositories create`,
  `gcloud auth configure-docker`):
  https://docs.cloud.google.com/artifact-registry/docs/docker/pushing-and-pulling
- En este repositorio: `docs/architecture/11--ESTRATEGIA-PRUEBAS.md` (gates y falso verde),
  `docs/architecture/12--ESTRATEGIA-LIBERACION.md` (criterios del canario),
  `docs/architecture/10--SLOS.md` (umbrales que se miran en cada ventana) y
  `docs/architecture/09--SEGURIDAD-API.md` (por qué la sonda espera 401).
