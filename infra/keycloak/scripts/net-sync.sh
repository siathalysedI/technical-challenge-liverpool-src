#!/usr/bin/env bash
# net-sync.sh — publica la IP efímera en DuckDNS y en Atlas Network Access.
# Uso: net-sync.sh [--ip IP] [--ensure-vm] [--owner-ip auto] [--no-atlas] [--no-duckdns] [--dry-run]
# Salida (stdout): IP=, DUCKDNS=, ATLAS=  (todo lo demás a stderr)
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
KEYCLOAK_DIR_LOCAL="$(dirname "$SCRIPT_DIR")"
CONFIG_FILE="$KEYCLOAK_DIR_LOCAL/config/keycloak-config.yaml"

# ── Defaults ──────────────────────────────────────────────────────────────────
IP=""
ENSURE_VM=false
OWNER_IP=false
DO_ATLAS=true
DO_DUCKDNS=true
DRY_RUN=false
PROJECT_ID_OVERRIDE=""

# ── Flags ─────────────────────────────────────────────────────────────────────
while [ $# -gt 0 ]; do
  case "$1" in
    --ip=*)         IP="${1#--ip=}"; shift ;;
    --ip)           shift; IP="${1:-}"; shift ;;
    --ensure-vm)    ENSURE_VM=true; shift ;;
    --owner-ip)     shift; [ "${1:-}" = "auto" ] && OWNER_IP=true; shift ;;
    --owner-ip=auto) OWNER_IP=true; shift ;;
    --no-atlas)     DO_ATLAS=false; shift ;;
    --no-duckdns)   DO_DUCKDNS=false; shift ;;
    --dry-run)      DRY_RUN=true; shift ;;
    --project-id=*) PROJECT_ID_OVERRIDE="${1#--project-id=}"; shift ;;
    --print-ip)     PRINT_IP_ONLY=true; shift ;;
    *) echo "Unknown flag: $1" >&2; exit 1 ;;
  esac
done
PRINT_IP_ONLY="${PRINT_IP_ONLY:-false}"

# ── Helpers ───────────────────────────────────────────────────────────────────
log() { echo "[$(date +%H:%M:%S)] $*" >&2; }
fail() { echo "ERROR: $*" >&2; exit 1; }
cfg() { yq -r ".$1 // \"\"" "$CONFIG_FILE" 2>/dev/null || echo ""; }

command -v yq >/dev/null 2>&1 || fail "falta yq (brew install yq)"
[ -f "$CONFIG_FILE" ] || fail "no existe $CONFIG_FILE"

DUCKDNS_SUBDOMAIN="$(cfg network.duckdns.subdomain)"
DUCKDNS_SUBDOMAIN="${DUCKDNS_SUBDOMAIN:-postings-challenges-liverpool-keycloak}"
DUCKDNS_TOKEN_SECRET="$(cfg network.duckdns.tokenSecret)"
DUCKDNS_TOKEN_SECRET="${DUCKDNS_TOKEN_SECRET:-duckdns-token}"
ATLAS_PROJECT_ID_CFG="$(cfg network.atlas.projectId)"
MANAGED_COMMENTS="$(cfg network.atlas.managedComments[])"
[ -z "$MANAGED_COMMENTS" ] && MANAGED_COMMENTS=$'keycloak-vm (auto)\nowner-laptop (auto)\ncloud-run-nat (auto)'

GCP_PROJECT="liverpool-princ-eng-exam"
VM_NAME="keycloak-vm"
VM_ZONE="us-central1-a"

# ── 1. Resolver IP ────────────────────────────────────────────────────────────
if [ -z "$IP" ]; then
  if $ENSURE_VM; then
    log "Arrancando VM para obtener IP efímera..."
    gcloud compute instances start "$VM_NAME" --zone="$VM_ZONE" --project="$GCP_PROJECT" >&2
    log "Esperando IP..."
    for _ in $(seq 1 30); do
      IP="$(gcloud compute instances describe "$VM_NAME" --zone="$VM_ZONE" --project="$GCP_PROJECT" --format='value(networkInterfaces[0].accessConfigs[0].natIP)' 2>/dev/null || true)"
      [ -n "$IP" ] && break
      sleep 2
    done
    # Sin acceso externo (p. ej. tras liberar la IP estática): se crea uno efímero.
    if [ -z "$IP" ]; then
      log "La VM no tiene IP externa: añadiendo acceso efímero external-nat..."
      gcloud compute instances add-access-config "$VM_NAME" --zone="$VM_ZONE" --project="$GCP_PROJECT" --access-config-name=external-nat >&2
      IP="$(gcloud compute instances describe "$VM_NAME" --zone="$VM_ZONE" --project="$GCP_PROJECT" --format='value(networkInterfaces[0].accessConfigs[0].natIP)' 2>/dev/null || true)"
    fi
  else
    IP="$(gcloud compute instances describe "$VM_NAME" --zone="$VM_ZONE" --project="$GCP_PROJECT" --format='value(networkInterfaces[0].accessConfigs[0].natIP)' 2>/dev/null || true)"
  fi
fi
[ -n "$IP" ] || fail "no se pudo resolver la IP (VM parada? usa --ensure-vm)"
log "IP resuelta: $IP"

# IP de salida de Cloud Run (Cloud NAT estático de pedidos-nat-ip).
NAT_IP=""
NAT_IP="$(gcloud compute addresses describe pedidos-nat-ip --region=us-central1 --project="$GCP_PROJECT" --format='value(address)' 2>/dev/null || true)"
if [ -n "$NAT_IP" ]; then log "NAT IP resuelta: $NAT_IP"; else log "AVISO: no se pudo resolver pedidos-nat-ip. Se salta cloud-run-nat."; fi

# ── 2. DuckDNS ────────────────────────────────────────────────────────────────
DUCKDNS_STATUS="SKIPPED"
if $DO_DUCKDNS; then
  # Obtener token
  DUCKDNS_TOKEN="${DUCKDNS_TOKEN:-}"
  if [ -z "$DUCKDNS_TOKEN" ]; then
    if gcloud secrets describe "$DUCKDNS_TOKEN_SECRET" --project="$GCP_PROJECT" >/dev/null 2>&1; then
      DUCKDNS_TOKEN="$(gcloud secrets versions access latest --secret="$DUCKDNS_TOKEN_SECRET" --project="$GCP_PROJECT" 2>/dev/null || true)"
    fi
  fi
  if [ -z "$DUCKDNS_TOKEN" ]; then
    log "AVISO: sin token de DuckDNS (env DUCKDNS_TOKEN o secret $DUCKDNS_TOKEN_SECRET). Se salta DuckDNS."
    DUCKDNS_STATUS="NO_TOKEN"
  else
    if $DRY_RUN; then
      log "[dry-run] GET https://www.duckdns.org/update?domains=$DUCKDNS_SUBDOMAIN&token=***&ip=$IP"
      DUCKDNS_STATUS="DRY_RUN"
    else
      RESP="$(curl -s -m 15 "https://www.duckdns.org/update?domains=${DUCKDNS_SUBDOMAIN}&token=${DUCKDNS_TOKEN}&ip=${IP}" || true)"
      log "DuckDNS respuesta: $RESP"
      if [ "$RESP" = "OK" ]; then
        DUCKDNS_STATUS="OK"
      else
        DUCKDNS_STATUS="FAIL ($RESP)"
      fi
    fi
  fi
fi

# ── 3. Atlas (O1: CLI) ────────────────────────────────────────────────────────
ATLAS_STATUS="SKIPPED"
if $DO_ATLAS; then
  if ! command -v atlas >/dev/null 2>&1; then
    log "AVISO: atlas CLI no instalado. Se salta Atlas."
    ATLAS_STATUS="NO_CLI"
  else
    # Project ID: override > config > perfil del CLI
    PID="$PROJECT_ID_OVERRIDE"
    [ -z "$PID" ] && PID="$ATLAS_PROJECT_ID_CFG"
    if [ -z "$PID" ]; then
      PID="$(atlas projects list -o json 2>/dev/null | jq -r '.results[0].id // .[0].id // empty' 2>/dev/null || true)"
    fi
    if [ -z "$PID" ]; then
      log "AVISO: no se pudo resolver el project ID de Atlas. Se salta Atlas."
      ATLAS_STATUS="NO_PROJECT"
    else
      log "Atlas project ID: $PID"
      if $DRY_RUN; then
        log "[dry-run] borraría entradas gestionadas y añadiría $IP/32"
        ATLAS_STATUS="DRY_RUN"
      else
        # Borrar solo las entradas gestionadas (no las existentes del usuario)
        for comment in $MANAGED_COMMENTS; do
          # leer entries con ese comment
          atlas accessLists list --projectId "$PID" -o json 2>/dev/null \
            | jq -r --arg c "$comment" '.results[] | select(.comment == $c) | .cidrBlock' 2>/dev/null \
            | while read -r entry; do
                [ -z "$entry" ] && continue
                log "Borrando entrada gestionada: $entry ($comment)"
                atlas accessLists delete "$entry" --projectId "$PID" --force >&2 2>&1 || true
              done
        done
        # Añadir la nueva (IP efímera)
        log "Añadiendo $IP/32 (keycloak-vm (auto))"
        atlas accessLists create "$IP/32" --type cidrBlock --comment "keycloak-vm (auto)" --projectId "$PID" -o json >&2 2>&1 || log "AVISO: create falló (puede que ya exista)"
        # Portátil
        if $OWNER_IP; then
          log "Añadiendo IP del portátil (owner-laptop (auto))"
          atlas accessLists create --currentIp --type ipAddress --comment "owner-laptop (auto)" --projectId "$PID" -o json >&2 2>&1 || log "AVISO: create portátil falló (puede que ya exista)"
        fi
        # Cloud Run (NAT estático)
        if [ -n "$NAT_IP" ]; then
          log "Añadiendo $NAT_IP/32 (cloud-run-nat (auto))"
          atlas accessLists create "$NAT_IP/32" --type cidrBlock --comment "cloud-run-nat (auto)" --projectId "$PID" -o json >&2 2>&1 || log "AVISO: create NAT falló (puede que ya exista)"
        fi
        ATLAS_STATUS="OK"
      fi
    fi
  fi
fi

# ── 4. Salida ─────────────────────────────────────────────────────────────────
if $PRINT_IP_ONLY; then
  echo "$IP"
else
  echo "IP=$IP"
  echo "DUCKDNS=$DUCKDNS_STATUS"
  echo "ATLAS=$ATLAS_STATUS"
fi

# Código de salida: error si algo crítico falló
if [[ "$DUCKDNS_STATUS" == FAIL* ]] || [ "$ATLAS_STATUS" = "NO_CLI" ] || [ "$ATLAS_STATUS" = "NO_PROJECT" ]; then
  exit 1
fi
exit 0
