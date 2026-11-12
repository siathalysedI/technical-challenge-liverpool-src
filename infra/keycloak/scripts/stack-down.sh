#!/usr/bin/env bash
# stack-down.sh — baja el stack sin destruir nada.
# Uso: stack-down.sh [--keep-ip] [--release-nat] [--all] [--dry-run]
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

while [ $# -gt 0 ]; do
  case "$1" in
    --keep-ip)     KEEP_IP=true; shift ;;
    --release-nat) RELEASE_NAT=true; shift ;;
    --all)         RELEASE_NAT=true; shift ;;
    --dry-run)     DRY_RUN=true; shift ;;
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
# Parada ordenada de Keycloak y Postgres. Antes se ocultaba el error (2>/dev/null || true)
# y no se comprobaba nada. Ahora: se comprueba con `docker compose ps` que no queda nada corriendo.
log "Parando contenedores en la VM (docker compose stop)..."
if $DRY_RUN; then
  echo "[dry-run] gcloud compute ssh $VM_NAME ... docker compose stop; docker compose ps" >&2
  CONTAINERS_STOPPED="dry-run"
else
  CONTAINERS_STOPPED="unknown"
  if gcloud compute ssh "$VM_NAME" --zone="$VM_ZONE" --project="$GCP_PROJECT" \
       --command="cd $COMPOSE_DIR && docker compose stop --timeout 60 && docker compose ps --format '{{.Service}} {{.State}}'" > /tmp/liverpool-stack-down-compose.txt 2>&1; then
    if grep -q 'running' /tmp/liverpool-stack-down-compose.txt; then
      CONTAINERS_STOPPED="no"
      log "AVISO: quedan contenedores en estado running:"; grep 'running' /tmp/liverpool-stack-down-compose.txt >&2
    else
      CONTAINERS_STOPPED="yes"
      log "Contenedores parados (verificado con docker compose ps)."
    fi
  else
    log "AVISO: no se pudo conectar por SSH para parar los contenedores. La VM se apagará sin parada ordenada."
  fi
fi

# ── 2. Parar la VM ───────────────────────────────────────────────────────────
log "Parando VM $VM_NAME..."
run "gcloud compute instances stop $VM_NAME --zone=$VM_ZONE --project=$GCP_PROJECT"

# ── 3. IP estática keycloak-ip (reservada = cobra ~$7/mes con la VM parada) ─
# La reserva es regional (us-central1), no de zona. Se desconecta de la VM y se libera;
# al subir, la VM recibe una IP efímera y net-sync la publica en DuckDNS y Atlas.
REGION="${VM_ZONE%-*}"
if $KEEP_IP; then
  log "--keep-ip: IP estática conservada (coste ~\$7/mes con la VM parada)."
elif gcloud compute addresses describe "$IP_NAME" --region="$REGION" --project="$GCP_PROJECT" >/dev/null 2>&1; then
  log "Liberando IP estática $IP_NAME (se desconecta de $VM_NAME y se borra la reserva)..."
  run "gcloud compute instances delete-access-config $VM_NAME --access-config-name=external-nat --zone=$VM_ZONE --project=$GCP_PROJECT || true"
  run "gcloud compute addresses delete $IP_NAME --region=$REGION --project=$GCP_PROJECT --quiet"
else
  log "No hay IP estática $IP_NAME: nada que liberar."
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

case "$CONTAINERS_STOPPED" in
  yes)     CONT_MSG="Keycloak containers stopped (verified)" ;;
  no)      CONT_MSG="Keycloak containers STILL RUNNING (not stopped)" ;;
  unknown) CONT_MSG="Keycloak containers NOT verified (SSH unavailable)" ;;
  *)       CONT_MSG="dry-run" ;;
esac
if $DRY_RUN; then log "Dry-run terminado: nada se ha tocado."; else log "${CONT_MSG}. VM stopped. Coste estimado: ~\$3/mes (disco + NAT)."; fi
