#!/usr/bin/env bash
# stack-down.sh — baja el stack sin destruir nada.
# Uso: stack-down.sh [--keep-ip] [--release-nat] [--all] [--ip IP] [--dry-run]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
KEYCLOAK_DIR_LOCAL="$(dirname "$SCRIPT_DIR")"
CONFIG_FILE="$KEYCLOAK_DIR_LOCAL/config/keycloak-config.yaml"

GCP_PROJECT="liverpool-princ-eng-exam"
VM_NAME="keycloak-vm"
VM_ZONE="us-central1-a"
IP_NAME="keycloak-ip"
NAT_NAME="pedidos-nat"
NAT_ROUTER="pedidos-nat-router"
NAT_REGION="us-central1"
COMPOSE_DIR="/opt/keycloak"

KEEP_IP=false
RELEASE_NAT=false
DRY_RUN=false
IP=""

while [ $# -gt 0 ]; do
  case "$1" in
    --keep-ip)     KEEP_IP=true; shift ;;
    --release-nat) RELEASE_NAT=true; shift ;;
    --all)         RELEASE_NAT=true; shift ;;
    --dry-run)     DRY_RUN=true; shift ;;
    --ip=*)        IP="${1#--ip=}"; shift ;;
    --ip)          shift; IP="${1:-}"; shift ;;
    *) echo "Unknown flag: $1" >&2; exit 1 ;;
  esac
done

log() { echo "[$(date +%H:%M:%S)] $*"; }
fail() { echo "ERROR: $*" >&2; exit 1; }
cfg() { yq -r ".$1 // \"\"" "$CONFIG_FILE" 2>/dev/null || echo ""; }
command -v yq >/dev/null 2>&1 || fail "falta yq"

run() {
  if $DRY_RUN; then
    echo "[dry-run] $*" >&2
  else
    log "Ejecutando: $*"
    bash -c "$*"
  fi
}

# ── 1. Parar contenedores en la VM ───────────────────────────────────────────
log "Parando contenedores en la VM..."
run "gcloud compute ssh $VM_NAME --zone=$VM_ZONE --project=$GCP_PROJECT --command='cd $COMPOSE_DIR && docker compose stop' 2>/dev/null || true"

# ── 2. Parar la VM ───────────────────────────────────────────────────────────
log "Parando VM $VM_NAME..."
run "gcloud compute instances stop $VM_NAME --zone=$VM_ZONE --project=$GCP_PROJECT"

# ── 3. IP efímera: se libera sola. Si hay IP estática, liberar salvo --keep-ip ─
if [ -n "$IP" ]; then
  # IP dada explícitamente: intentar liberar si es estática
  if ! $KEEP_IP; then
    if gcloud compute addresses describe "$IP_NAME" --region="$VM_ZONE" --project="$GCP_PROJECT" >/dev/null 2>&1; then
      log "Liberando IP estática $IP_NAME..."
      run "gcloud compute addresses delete $IP_NAME --region=$VM_ZONE --project=$GCP_PROJECT --quiet"
    else
      log "IP efímera: se libera sola al parar la VM. Nada que hacer."
    fi
  else
    log "--keep-ip: IP conservada (coste ~\$7/mes si la VM está parada)."
  fi
else
  # Sin IP explícita: comprobar si existe keycloak-ip estática
  if ! $KEEP_IP && gcloud compute addresses describe "$IP_NAME" --region="$VM_ZONE" --project="$GCP_PROJECT" >/dev/null 2>&1; then
    log "Liberando IP estática $IP_NAME..."
    run "gcloud compute addresses delete $IP_NAME --region=$VM_ZONE --project=$GCP_PROJECT --quiet"
  else
    log "IP efímera: se libera sola al parar la VM. Nada que hacer."
  fi
fi

# ── 4. Eliminar entrada gestionada de Atlas (la efímera) ─────────────────────
if command -v atlas >/dev/null 2>&1; then
  PID="$(yq -r '.network.atlas.projectId // ""' "$CONFIG_FILE" 2>/dev/null || echo "")"
  [ -z "$PID" ] && PID="$(atlas projects list -o json 2>/dev/null | jq -r '.results[0].id // .[0].id // empty' 2>/dev/null || true)"
  if [ -n "$PID" ]; then
    log "Eliminando entrada 'keycloak-vm (auto)' de Atlas..."
    if $DRY_RUN; then
      echo "[dry-run] atlas accessLists delete <keycloak-vm (auto) entry> --projectId $PID --force" >&2
    else
      atlas accessLists list --projectId "$PID" -o json 2>/dev/null \
        | jq -r '.results[] | select(.comment == "keycloak-vm (auto)") | .cidrBlock' 2>/dev/null \
        | while read -r entry; do
            [ -z "$entry" ] && continue
            log "Borrando: $entry"
            atlas accessLists delete "$entry" --projectId "$PID" --force 2>/dev/null || true
          done
    fi
  fi
fi

# ── 5. NAT (opcional) ────────────────────────────────────────────────────────
if $RELEASE_NAT; then
  log "Eliminando NAT $NAT_NAME..."
  run "gcloud compute routers nats delete $NAT_NAME --router=$NAT_ROUTER --region=$NAT_REGION --project=$GCP_PROJECT --quiet"
fi

if $DRY_RUN; then log "Dry-run terminado: nada se ha tocado."; else log "Stack bajado. Coste estimado: ~\$3/mes (disco + NAT)."; fi
