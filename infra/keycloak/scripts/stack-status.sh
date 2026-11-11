#!/usr/bin/env bash
# stack-status.sh — tabla de estado + coste estimado.
# Uso: stack-status.sh [--ip IP]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
KEYCLOAK_DIR_LOCAL="$(dirname "$SCRIPT_DIR")"
CONFIG_FILE="$KEYCLOAK_DIR_LOCAL/config/keycloak-config.yaml"

GCP_PROJECT="liverpool-princ-eng-exam"
VM_NAME="keycloak-vm"
VM_ZONE="us-central1-a"
NAT_NAME="pedidos-nat"
NAT_REGION="us-central1"


log() { echo "$*"; }
cfg() { yq -r ".$1 // \"\"" "$CONFIG_FILE" 2>/dev/null || echo ""; }

VM_STATUS="$(gcloud compute instances describe "$VM_NAME" --zone="$VM_ZONE" --project="$GCP_PROJECT" --format='value(status)' 2>/dev/null || echo "NOT_FOUND")"
VM_TYPE="$(gcloud compute instances describe "$VM_NAME" --zone="$VM_ZONE" --project="$GCP_PROJECT" --format='value(machineType.basename())' 2>/dev/null || echo "N/A")"
VM_IP="$(gcloud compute instances describe "$VM_NAME" --zone="$VM_ZONE" --project="$GCP_PROJECT" --format='value(networkInterfaces[0].accessConfigs[0].natIP)' 2>/dev/null || echo "N/A")"

log "══════════════════════════════════════════════════"
log "  STACK STATUS — Keycloak (liverpool challenge)"
log "══════════════════════════════════════════════════"
log ""
log "── VM ──────────────────────────────────────────────"
log "  Nombre:     $VM_NAME"
log "  Estado:     $VM_STATUS"
log "  Tipo:       $VM_TYPE"
log "  IP externa: $VM_IP"
log ""

log "── Disco ───────────────────────────────────────────"
DISK_SIZE="$(gcloud compute disks describe "${VM_NAME}" --zone="$VM_ZONE" --project="$GCP_PROJECT" --format='value(sizeGb)' 2>/dev/null || echo "N/A")"
log "  Tamaño: ${DISK_SIZE} GB  (~\$2/mes)"
log ""

log "── Firewall ────────────────────────────────────────"
if gcloud compute firewall-rules describe "allow-ssh-owner" --project="$GCP_PROJECT" >/dev/null 2>&1; then
  LIVE="$(gcloud compute firewall-rules describe "allow-ssh-owner" --project="$GCP_PROJECT" --format='value(sourceRanges)' 2>/dev/null | tr ';' ' ')"
  log "  allow-ssh-owner: $LIVE"
else
  log "  allow-ssh-owner: (no existe)"
fi
RDP_STATUS="$(gcloud compute firewall-rules describe "default-allow-rdp" --project="$GCP_PROJECT" --format='value(disabled)' 2>/dev/null || echo "N/A")"
log "  default-allow-rdp: disabled=$RDP_STATUS"
log ""

log "── NAT ─────────────────────────────────────────────"
if gcloud compute routers nats describe "$NAT_NAME" --router="pedidos-nat-router" --region="$NAT_REGION" --project="$GCP_PROJECT" >/dev/null 2>&1; then
  NAT_IP="$(gcloud compute addresses describe "pedidos-nat-ip" --region="$NAT_REGION" --project="$GCP_PROJECT" --format='value(address)' 2>/dev/null || echo "N/A")"
  log "  $NAT_NAME: EXISTS (IP: $NAT_IP)  (~\$1/mes)"
else
  log "  $NAT_NAME: NO EXISTE"
fi
log ""

log "── Cloud Run ───────────────────────────────────────"
for svc in pedidos-frontend pedidos-backend pedidos-gateway; do
  CR_STATUS="$(gcloud run services describe "$svc" --region=us-central1 --project="$GCP_PROJECT" --format='value(status.conditions[0].status)' 2>/dev/null || echo "N/A")"
  log "  $svc: $CR_STATUS"
done
log ""

log "── Secretos ────────────────────────────────────────"
SECRET_COUNT="$(gcloud secrets list --project="$GCP_PROJECT" --format='value(name)' 2>/dev/null | wc -l | tr -d ' ')"
log "  Total: $SECRET_COUNT"
log ""

log "── Atlas Network Access ────────────────────────────"
if command -v atlas >/dev/null 2>&1; then
  PID="$(cfg network.atlas.projectId)"
  [ -z "$PID" ] && PID="$(atlas projects list -o json 2>/dev/null | jq -r '.results[0].id // .[0].id // empty' 2>/dev/null || true)"
  if [ -n "$PID" ]; then
    atlas accessLists list --projectId "$PID" -o json 2>/dev/null | jq -r '.results[] | "  \(.ipAddress)  \(.comment)"' 2>/dev/null || log "  (error leyendo Atlas)"
  else
    log "  (sin project ID)"
  fi
else
  log "  (atlas CLI no instalado)"
fi
log ""

log "── DuckDNS ─────────────────────────────────────────"
log "  (verificar manualmente: nslookup postings-challenges-liverpool-keycloak.duckdns.org)"
log ""

log "── Coste estimado ──────────────────────────────────"
if [ "$VM_STATUS" = "RUNNING" ]; then
  log "  Estado: ENCENDIDO  →  ~\$15/mes (VM + disco + NAT)"
else
  log "  Estado: PARADO     →  ~\$3/mes (disco + NAT, IP efímera liberada)"
fi
log "  --all (solo disco):  ~\$2/mes"
log "══════════════════════════════════════════════════"
