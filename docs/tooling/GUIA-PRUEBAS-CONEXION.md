# Guía: Pruebas de Conexión y Verificación End-to-End

## Prerrequisitos

```bash
# Configurar proyecto
export PROJECT_ID=liverpool-princ-eng-exam
export REGION=us-central1
gcloud config set project $PROJECT_ID

# Obtener URL del servicio backend
BACKEND_URL=$(gcloud run services describe pedidos-service --region=$REGION --format="value(status.url)")
echo "Backend: $BACKEND_URL"

# Obtener URL del servicio frontend
FRONTEND_URL=$(gcloud run services describe pedidos-frontend --region=$REGION --format="value(status.url)")
echo "Frontend: $FRONTEND_URL"
```

## 1. Backend Vivo - Health Check

```bash
# Health endpoint (actuator)
curl -v "$BACKEND_URL/actuator/health" | jq .

# Expected: {"status":"UP",...}
# Si 404 → actuator no configurado
# Si 503 → app no lista (startup probe fallando)
```

## 2. MongoDB Conectado

```bash
# Via health endpoint (incluye DB check si configurado)
curl -s "$BACKEND_URL/actuator/health" | jq '.components.db'

# Directo con mongosh (requiere VPC access / Cloud Shell en misma VPC)
mongosh "mongodb+srv://<cluster>.mongodb.net/pedidos" \
  --username <user> --password <pass> \
  --eval "db.runCommand({ping: 1})"

# Verificar desde Cloud Run (egress IP)
gcloud run services describe pedidos-service --region=$REGION \
  --format="value(template.metadata.annotations['run.googleapis.com/vpc-access-egress'])"
# Debe ser: all-traffic o private-ranges-only
```

## 3. Egress IP Verificación

```bash
# Ver configuración VPC connector
gcloud run services describe pedidos-service --region=$REGION \
  --format="value(template.spec.template.metadata.annotations['run.googleapis.com/vpc-access-connector'])"

# Ver IP de salida (desde el servicio)
curl -s "$BACKEND_URL/actuator/info" | jq .  # Si expone info con IP
# O deploy temporal de pod que haga curl ifconfig.me
```

## 4. End-to-End (E2E) - Flujo Completo

```bash
# 1. Crear pedido
ORDER_RESPONSE=$(curl -s -X POST "$BACKEND_URL/api/pedidos" \
  -H "Content-Type: application/json" \
  -d '{"cliente":"Test User","items":[{"producto":"SKU123","cantidad":2,"precio":99.99}]}')
echo "$ORDER_RESPONSE" | jq .

ORDER_ID=$(echo "$ORDER_RESPONSE" | jq -r .id)

# 2. Consultar pedido
curl -s "$BACKEND_URL/api/pedidos/$ORDER_ID" | jq .

# 3. Listar pedidos
curl -s "$BACKEND_URL/api/pedidos" | jq .

# 4. Verificar en MongoDB
mongosh "mongodb+srv://<cluster>.mongodb.net/pedidos" \
  --username <user> --password <pass> \
  --eval "db.pedidos.find({_id: ObjectId('$ORDER_ID')})"
```

## 5. Frontend - Verificación Básica

```bash
# Cargar página principal
curl -s -o /dev/null -w "%{http_code}" "$FRONTEND_URL"
# Expected: 200

# Verificar que carga assets (JS/CSS)
curl -s "$FRONTEND_URL" | grep -c "\.js\|\.css"
# Expected: > 0
```

## 6. Troubleshooting Auth / JWT

```bash
# Ver issuer-uri configurado
gcloud run services describe pedidos-service --region=$REGION \
  --format="value(template.spec.template.spec.containers[0].env[])" | grep JWT

# Test token (si Keycloak accesible)
TOKEN=$(curl -s -X POST "https://keycloak-url/realms/liverpool/protocol/openid-connect/token" \
  -H "Content-Type: application/x-www-form-urlencoded" \
  -d "grant_type=client_credentials&client_id=backend&client_secret=<secret>" | jq -r .access_token)

curl -H "Authorization: Bearer $TOKEN" "$BACKEND_URL/api/pedidos"
```

## 7. k6 Load Test (GUIA-DEPLOY.md §7)

```bash
cd src/infra/k6
k6 run --env BACKEND_URL=$BACKEND_URL script.js
# Verificar: p95 < 500ms, error_rate < 1%, throughput > 100 RPS
```

## 8. Logs y Debugging

```bash
# Logs backend (últimos 100 líneas)
gcloud logging read "resource.type=cloud_run_revision AND resource.labels.service_name=pedidos-service" --limit=100 --format="json" | jq -r '.[].textPayload'

# Logs frontend
gcloud logging read "resource.type=cloud_run_revision AND resource.labels.service_name=pedidos-frontend" --limit=50 --format="json" | jq -r '.[].textPayload'

# Streaming logs en tiempo real
gcloud logging tail "resource.type=cloud_run_revision AND resource.labels.service_name=pedidos-service"
```

## 9. Checklist Rápido Pre-Entrega

- [ ] Backend `/actuator/health` → `{"status":"UP"}`
- [ ] Frontend carga (HTTP 200)
- [ ] E2E: crear → leer → listar pedidos OK
- [ ] MongoDB ping OK
- [ ] k6: p95 < 500ms, error_rate < 1%
- [ ] Canario: 10% → 50% → 100% sin errores 5xx
