#!/usr/bin/env bash
# status-keycloak.sh — Muestra el estado de todos los recursos de Keycloak
set -euo pipefail
PROJECT="liverpool-princ-eng-exam"; REGION="us-central1"; ZONE="us-central1-a"
VM_NAME="keycloak-vm"; IP_NAME="keycloak-ip"; FIREWALL_NAME="allow-keycloak"
SUBDOMAIN="postings-challenges-liverpool-keycloak"; HOST="${SUBDOMAIN}.duckdns.org"

echo "=== VM ==="
gcloud compute instances describe "$VM_NAME" --zone="$ZONE" --project="$PROJECT" \
  --format='table(name,status,machineType,zone,networkInterfaces[0].accessConfigs[0].natIP)' 2>&1 | tail -3

echo ""
echo "=== IP estática ==="
gcloud compute addresses describe "$IP_NAME" --region="$REGION" --project="$PROJECT" \
  --format='table(name,address,status,region)' 2>&1 | tail -3

echo ""
echo "=== Firewall ==="
gcloud compute firewall-rules describe "$FIREWALL_NAME" --project="$PROJECT" \
  --format='table(name,direction,allowed,sourceRanges,targetTags)' 2>&1 | tail -3

echo ""
echo "=== DNS ==="
echo "dig: $(dig +short ${HOST} 2>/dev/null || echo 'no resuelve')"
echo "nslookup: $(nslookup ${HOST} 2>/dev/null | grep Address | tail -1 || echo 'no resuelve')"

echo ""
echo "=== Keycloak (OIDC Discovery) ==="
curl -sS -o /dev/null -w "HTTP %{http_code}" "https://${HOST}/realms/liverpool/.well-known/openid-configuration" 2>&1
echo ""

echo ""
echo "=== Containers (SSH) ==="
gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" \
  --command="cd /opt/keycloak && docker compose ps --format '{{.Name}}: {{.Status}}'" 2>&1 | tail -5
