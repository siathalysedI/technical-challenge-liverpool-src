#!/usr/bin/env bash
# firewall-ssh-ip.sh — gestiona la regla allow-ssh-owner con los rangos del config.
# Uso: firewall-ssh-ip.sh {apply|add <CIDR>|remove <CIDR>|list|reset}
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
KEYCLOAK_DIR_LOCAL="$(dirname "$SCRIPT_DIR")"
CONFIG_FILE="$KEYCLOAK_DIR_LOCAL/config/keycloak-config.yaml"

GCP_PROJECT="liverpool-princ-eng-exam"
RULE_NAME="allow-ssh-owner"
DEFAULT_RULE="default-allow-ssh"
PORT="22"

log() { echo "[$(date +%H:%M:%S)] $*"; }
fail() { echo "ERROR: $*" >&2; exit 1; }
cfg() { yq -r ".$1 // \"\"" "$CONFIG_FILE" 2>/dev/null || echo ""; }

command -v yq >/dev/null 2>&1 || fail "falta yq (brew install yq)"
[ -f "$CONFIG_FILE" ] || fail "no existe $CONFIG_FILE"

# Rangos del config
config_cidrs() {
  yq -r '.network.sshAllowedCidrs[]' "$CONFIG_FILE" 2>/dev/null | grep -v '^null$' || true
}

# Rangos vivos en GCP
live_cidrs() {
  gcloud compute firewall-rules describe "$RULE_NAME" --project="$GCP_PROJECT" \
    --format='value(sourceRanges)' 2>/dev/null | tr ';' '\n' | sed '/^$/d' || true
}

ensure_rule_exists() {
  if ! gcloud compute firewall-rules describe "$RULE_NAME" --project="$GCP_PROJECT" >/dev/null 2>&1; then
    log "Creando regla $RULE_NAME..."
    local cidrs; cidrs="$(config_cidrs | tr '\n' ',' | sed 's/,$//')"
    gcloud compute firewall-rules create "$RULE_NAME" \
      --project="$GCP_PROJECT" \
      --direction=INGRESS --action=ALLOW --rules=tcp:$PORT \
      --source-ranges="$cidrs" --target-tags=keycloak \
      --description="SSH solo a IPs del owner (config/keycloak-config.yaml)" >&2
    # Deshabilitar default-allow-ssh (no borrar)
    if gcloud compute firewall-rules describe "$DEFAULT_RULE" --project="$GCP_PROJECT" >/dev/null 2>&1; then
      log "Deshabilitando $DEFAULT_RULE (no se borra)..."
      gcloud compute firewall-rules update "$DEFAULT_RULE" --project="$GCP_PROJECT" --disabled >&2
    fi
  fi
}

cmd_apply() {
  ensure_rule_exists
  local cidrs; cidrs="$(config_cidrs | tr '\n' ',' | sed 's/,$//')"
  [ -z "$cidrs" ] && fail "sin CIDRs en el config"
  log "Aplicando rangos: $cidrs"
  gcloud compute firewall-rules update "$RULE_NAME" --project="$GCP_PROJECT" --source-ranges="$cidrs" >&2
  log "OK"
}

cmd_add() {
  local cidr="$1"
  [ -z "$cidr" ] && fail "falta CIDR"
  # Añadir al config si no existe
  if ! yq -r '.network.sshAllowedCidrs[]' "$CONFIG_FILE" | grep -qx "$cidr"; then
    yq -i ".network.sshAllowedCidrs += [\"$cidr\"]" "$CONFIG_FILE"
    log "Añadido $cidr al config"
  else
    log "$cidr ya estaba en el config"
  fi
  cmd_apply
}

cmd_remove() {
  local cidr="$1"
  [ -z "$cidr" ] && fail "falta CIDR"
  yq -i "del(.network.sshAllowedCidrs[] | select(. == \"$cidr\"))" "$CONFIG_FILE"
  log "Eliminado $cidr del config"
  cmd_apply
}

cmd_list() {
  echo "=== Config (declarativo) ==="
  config_cidrs | sed 's/^/  /'
  echo "=== Vivo en GCP ($RULE_NAME) ==="
  local live; live="$(live_cidrs)"
  if [ -z "$live" ]; then
    echo "  (regla no existe o sin rangos)"
  else
    echo "$live" | sed 's/^/  /'
  fi
  # Drift
  local drift=false
  while IFS= read -r c; do
    [ -z "$c" ] && continue
    if ! echo "$live" | grep -qx "$c"; then drift=true; fi
  done < <(config_cidrs)
  while IFS= read -r c; do
    [ -z "$c" ] && continue
    if ! config_cidrs | grep -qx "$c"; then drift=true; fi
  done < <(echo "$live")
  if $drift; then
    echo "=== DRIFT DETECTADO ==="
  else
    echo "=== Sin drift ==="
  fi
}

cmd_reset() {
  # Restaurar config al valor por defecto
  yq -i '.network.sshAllowedCidrs = ["79.127.229.47/32"]' "$CONFIG_FILE"
  log "Config restaurado a 79.127.229.47/32"
  cmd_apply
}

# ── Main ──────────────────────────────────────────────────────────────────────
case "${1:-}" in
  apply)  cmd_apply ;;
  add)    cmd_add "${2:-}" ;;
  remove) cmd_remove "${2:-}" ;;
  list)   cmd_list ;;
  reset)  cmd_reset ;;
  *)
    echo "Uso: $0 {apply|add <CIDR>|remove <CIDR>|list|reset}" >&2
    exit 1
    ;;
esac
