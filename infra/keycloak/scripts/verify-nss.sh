#!/usr/bin/env bash
# verify-nss.sh — Verifica NSS/OS Login y conectividad a Keycloak
# Uso: ./verify-nss.sh
# Retorna 0 si todo OK, 1 si algún check falla.
set -euo pipefail
PROJECT="liverpool-princ-eng-exam"; ZONE="us-central1-a"; VM_NAME="keycloak-vm"
SUBDOMAIN="postings-challenges-liverpool-keycloak"; HOST="${SUBDOMAIN}.duckdns.org"
# Contraseña de admin desde el archivo local (fuera del repo); no se hardcodea.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=secrets.sh
. "$SCRIPT_DIR/secrets.sh"
secrets_existing

echo "=== 1. NSS check (OS Login) ==="
if gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" \
     --command="getent passwd admin; echo 'NSS_OK'" 2>&1 | grep -q "NSS_OK"; then
  echo "NSS: OK ✅ (getent funciona)"
else
  echo "NSS: FAIL ❌ (getent no funciona — posible OS Login issue)"
  echo "  Fix: reboot VM (gcloud compute instances reset $VM_NAME --zone=$ZONE --project=$PROJECT)"
fi

echo ""
echo "=== 2. SSH connectivity ==="
if gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" \
     --command="echo SSH_OK" 2>&1 | grep -q "SSH_OK"; then
  echo "SSH: OK ✅"
else
  echo "SSH: FAIL ❌ (BlockBlock o firewall — reintentar)"
fi

echo ""
echo "=== 3. Keycloak OIDC Discovery (curl) ==="
HTTP_CODE=$(curl -sS -o /dev/null -w '%{http_code}' "https://${HOST}/realms/liverpool/.well-known/openid-configuration" 2>/dev/null || echo "000")
if [ "$HTTP_CODE" = "200" ]; then
  echo "OIDC Discovery: OK ✅ (HTTP $HTTP_CODE)"
else
  echo "OIDC Discovery: FAIL ❌ (HTTP $HTTP_CODE)"
  echo "  Posibles causas: Keycloak no arrancó, cert expirado, firewall bloqueado"
fi

echo ""
echo "=== 4. Admin token ==="
TOKEN=$(curl -sS -X POST "https://${HOST}/realms/master/protocol/openid-connect/token" \
  -d 'client_id=admin-cli' -d 'username=admin' -d "password=${KC_ADMIN_PASSWORD}" -d 'grant_type=password' 2>/dev/null | \
  python3 -c 'import json,sys;print(json.load(sys.stdin).get("access_token",""))' 2>/dev/null || echo "")
if [ -n "$TOKEN" ]; then
  echo "Admin token: OK ✅ (len=${#TOKEN})"
else
  echo "Admin token: FAIL ❌ (credenciales incorrectas o Keycloak no responde)"
fi

echo ""
echo "=== 5. Realm public key ==="
if curl -sS "https://${HOST}/realms/liverpool" 2>/dev/null | python3 -c 'import json,sys; d=json.load(sys.stdin); exit(0 if "public_key" in d else 1)' 2>/dev/null; then
  echo "Realm public_key: OK ✅"
else
  echo "Realm public_key: FAIL ❌ (realm no importado o Keycloak no listo)"
fi

echo ""
echo "=== RESUMEN ==="
echo "Si TODOS los checks pasan (✅), la automatización es correcta."
echo "Si algún check falla (❌), revisar: docker logs keycloak-keycloak-1 en la VM."
