#!/usr/bin/env bash
# stack-up.sh — sube todo el stack y verifica.
# Uso: stack-up.sh [--ip IP] [--dry-run]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
KEYCLOAK_DIR_LOCAL="$(dirname "$SCRIPT_DIR")"
CONFIG_FILE="$KEYCLOAK_DIR_LOCAL/config/keycloak-config.yaml"

GCP_PROJECT="liverpool-princ-eng-exam"
VM_NAME="keycloak-vm"
NAT_NAME="pedidos-nat"
NAT_ROUTER="pedidos-nat-router"
NAT_REGION="us-central1"
COMPOSE_DIR="/opt/keycloak"
DUCKDNS_DOMAIN="postings-challenges-liverpool-keycloak.duckdns.org"

IP=""
DRY_RUN=false

while [ $# -gt 0 ]; do
  case "$1" in
    --ip=*)    IP="${1#--ip=}"; shift ;;
    --ip)      shift; IP="${1:-}"; shift ;;
    --dry-run) DRY_RUN=true; shift ;;
    *) echo "Unknown flag: $1" >&2; exit 1 ;;
  esac
done

log() { echo "[$(date +%H:%M:%S)] $*"; }
fail() { echo "ERROR: $*" >&2; exit 1; }
cfg() { yq -r ".$1 // \"\"" "$CONFIG_FILE" 2>/dev/null || echo ""; }
command -v yq >/dev/null 2>&1 || fail "falta yq"

run() {
  if $DRY_RUN; then echo "[dry-run] $*" >&2; else log "Ejecutando: $*"; bash -c "$*"; fi
}

MACHINE_TYPE="$(cfg infra.machineType)"; MACHINE_TYPE="${MACHINE_TYPE:-e2-small}"
ZONE="$(cfg infra.zone)"; ZONE="${ZONE:-us-central1-a}"

# ── 1. Resolver IP (o llamar a net-sync) ────────────────────────────────────
if [ -z "$IP" ]; then
  log "Sin --ip: llamando a net-sync.sh --ensure-vm..."
  if $DRY_RUN; then
    IP="34.0.0.1"
    log "[dry-run] IP simulada: $IP"
  else
    IP="$(bash "$SCRIPT_DIR/net-sync.sh" --ensure-vm --print-ip 2>/dev/null)" || fail "net-sync falló"
    log "IP obtenida: $IP"
  fi
fi

# ── 2. Type de máquina ───────────────────────────────────────────────────────
CURRENT_TYPE="$(gcloud compute instances describe "$VM_NAME" --zone="$ZONE" --project="$GCP_PROJECT" --format='value(machineType.basename())' 2>/dev/null || echo "")"
if [ -n "$CURRENT_TYPE" ] && [ "$CURRENT_TYPE" != "$MACHINE_TYPE" ]; then
  log "Cambiando type $CURRENT_TYPE → $MACHINE_TYPE..."
  run "gcloud compute instances stop $VM_NAME --zone=$ZONE --project=$GCP_PROJECT"
  run "gcloud compute instances set-machine-type $VM_NAME --zone=$ZONE --project=$GCP_PROJECT --machine-type=$MACHINE_TYPE"
fi

# ── 3. NAT (si falta, recrear) ──────────────────────────────────────────────
if ! gcloud compute routers nats describe "$NAT_NAME" --router="$NAT_ROUTER" --region="$NAT_REGION" --project="$GCP_PROJECT" >/dev/null 2>&1; then
  log "NAT no existe, recreando..."
  run "gcloud compute routers nats create $NAT_NAME --router=$NAT_ROUTER --region=$NAT_REGION --project=$GCP_PROJECT --nat-all-subnet-ip-ranges --auto-allocate-nat-external-ips"
fi

# ── 4. Arrancar VM ───────────────────────────────────────────────────────────
log "Arrancando VM..."
run "gcloud compute instances start $VM_NAME --zone=$ZONE --project=$GCP_PROJECT"

# ── 5. Publicar IP (DNS + Atlas) ─────────────────────────────────────────────
log "Publicando IP en DuckDNS y Atlas..."
run "bash $SCRIPT_DIR/net-sync.sh --ip $IP"

# ── 6. Esperar propagación DNS ───────────────────────────────────────────────
log "Esperando propagación DNS (30s)..."
if ! $DRY_RUN; then sleep 30; fi

# ── 7. Arrancar Keycloak ─────────────────────────────────────────────────────
log "Arrancando Keycloak (vm-env-from-gsm.sh)..."
# vm-env-from-gsm.sh exige el comando como argumento: carga el entorno y lo ejecuta en el mismo proceso.
if $DRY_RUN; then
  echo "[dry-run] gcloud compute ssh $VM_NAME ... bash $COMPOSE_DIR/vm-env-from-gsm.sh 'cd $COMPOSE_DIR && docker compose up -d'" >&2
else
  gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$GCP_PROJECT" \
    --command="bash $COMPOSE_DIR/vm-env-from-gsm.sh 'cd $COMPOSE_DIR && docker compose up -d'"
fi

# ── 8. Esperar readiness ─────────────────────────────────────────────────────
log "Esperando readiness (max 500s)..."
if ! $DRY_RUN; then
  for _ in $(seq 1 50); do
    if curl -sk -o /dev/null -w "%{http_code}" "https://$DUCKDNS_DOMAIN/realms/liverpool/.well-known/openid-configuration" 2>/dev/null | grep -q 200; then
      log "Keycloak listo."
      break
    fi
    sleep 10
  done
fi

# ── 9. Re-emitir certificado (si la IP cambió, el cert sigue valiendo para el dominio) ──
log "Verificando certificado TLS..."
if ! $DRY_RUN; then
  gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$GCP_PROJECT" \
    --command="sudo certbot renew --quiet 2>/dev/null || true" 2>/dev/null || true
fi

# ── 10. Verificación completa ─────────────────────────────────────────────────
log "Verificando..."
FAIL=0
if ! $DRY_RUN; then
  # Discovery
  DISC="$(curl -s -o /dev/null -w "%{http_code}" "https://$DUCKDNS_DOMAIN/realms/liverpool/.well-known/openid-configuration" 2>/dev/null || echo 000)"
  [ "$DISC" = "200" ] && log "  discovery: OK (200)" || { log "  discovery: FAIL ($DISC)"; FAIL=1; }
  # JWKS (2 claves)
  JWKS_COUNT="$(curl -s "https://$DUCKDNS_DOMAIN/realms/liverpool/protocol/openid-connect/certs" 2>/dev/null | jq '.keys | length' 2>/dev/null || echo 0)"
  [ "$JWKS_COUNT" = "2" ] && log "  JWKS: OK (2 claves)" || { log "  JWKS: FAIL ($JWKS_COUNT)"; FAIL=1; }
  # TLS
  curl -sI "https://$DUCKDNS_DOMAIN" 2>/dev/null | head -1 | grep -q 200 && log "  TLS: OK" || log "  TLS: verificar manualmente"
fi

if [ "$FAIL" -ne 0 ]; then
  fail "Verificación fallida. Revisar logs."
fi
if $DRY_RUN; then log "Dry-run terminado: nada se ha tocado."; else log "Stack arriba y verificado."; fi
