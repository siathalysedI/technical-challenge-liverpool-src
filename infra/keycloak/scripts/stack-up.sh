#!/usr/bin/env bash
# stack-up.sh — sube todo el stack y verifica.
# Orden: NAT → arrancar VM → IP real → preflight SSH → publicar DNS/Atlas → Keycloak → verificación.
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

# ── 1. Preflight H1: la IP pública de esta máquina debe estar en la allowlist SSH ─
# api.ipify.org es una API pública de texto plano (sin HTML), justificada para esta comprobación.
OWNER_IP="$(curl -s -m 10 https://api.ipify.org || true)"
if [ -z "$OWNER_IP" ]; then
  log "AVISO: no se pudo leer la IP pública de esta máquina; no se comprueba la allowlist SSH."
elif yq -r '.network.sshAllowedCidrs[]' "$CONFIG_FILE" | grep -qx "$OWNER_IP/32"; then
  log "Preflight H1: $OWNER_IP/32 ya está en la allowlist SSH."
else
  log "Preflight H1: $OWNER_IP/32 NO está en la allowlist SSH. Añadiéndola con firewall-ssh-ip.sh..."
  if $DRY_RUN; then
    echo "[dry-run] bash $SCRIPT_DIR/firewall-ssh-ip.sh add $OWNER_IP/32" >&2
  else
    bash "$SCRIPT_DIR/firewall-ssh-ip.sh" add "$OWNER_IP/32" || fail "no se pudo añadir $OWNER_IP/32 a la allowlist SSH"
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

# ── 4. Arrancar VM y obtener IP real SIN publicarla todavía ─────────────────
log "Arrancando VM..."
run "gcloud compute instances start $VM_NAME --zone=$ZONE --project=$GCP_PROJECT"
if $DRY_RUN; then
  [ -n "$IP" ] || IP="34.0.0.1"
  log "[dry-run] IP simulada: $IP"
else
  if [ -z "$IP" ]; then
    IP="$(bash "$SCRIPT_DIR/net-sync.sh" --ensure-vm --print-ip --no-duckdns --no-atlas 2>/dev/null)" || fail "no se pudo obtener la IP de la VM"
  fi
  log "IP de la VM: $IP (aún sin publicar)"
fi

# ── 5. Preflight H4: SSH debe funcionar ANTES de publicar DNS/Atlas ─────────
log "Preflight H4: comprobando SSH a la VM..."
if $DRY_RUN; then
  echo "[dry-run] gcloud compute ssh $VM_NAME --command=true (reintentos)" >&2
else
  SSH_OK=false
  for _ in 1 2 3 4 5; do
    if gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$GCP_PROJECT" --command="true" >/dev/null 2>&1; then
      SSH_OK=true; break
    fi
    sleep 10
  done
  $SSH_OK || fail "SSH a $VM_NAME no responde tras 5 intentos. NO se ha publicado DNS ni Atlas: siguen como estaban."
  log "  SSH OK."
fi

# ── 6. Publicar IP (DNS + Atlas) ─────────────────────────────────────────────
log "Publicando IP en DuckDNS y Atlas..."
run "bash $SCRIPT_DIR/net-sync.sh --ip $IP"

# ── 7. Esperar propagación DNS ───────────────────────────────────────────────
log "Esperando propagación DNS (30s)..."
if ! $DRY_RUN; then sleep 30; fi

# ── 8. Arrancar Keycloak ─────────────────────────────────────────────────────
log "Arrancando Keycloak (vm-env-from-gsm.sh)..."
# vm-env-from-gsm.sh exige el comando como argumento: carga el entorno y lo ejecuta en el mismo proceso.
if $DRY_RUN; then
  echo "[dry-run] gcloud compute ssh $VM_NAME ... bash $COMPOSE_DIR/vm-env-from-gsm.sh 'cd $COMPOSE_DIR && docker compose up -d'" >&2
else
  gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$GCP_PROJECT" \
    --command="bash $COMPOSE_DIR/vm-env-from-gsm.sh 'cd $COMPOSE_DIR && docker compose up -d'"
fi

# ── 9. Esperar readiness ─────────────────────────────────────────────────────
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

# ── 10. Re-emitir certificado si hace falta ─────────────────────────────────
log "Verificando certificado TLS..."
if ! $DRY_RUN; then
  gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$GCP_PROJECT" \
    --command="sudo certbot renew --quiet 2>/dev/null || true" 2>/dev/null || true
fi

# ── 11. Verificación completa ─────────────────────────────────────────────────
log "Verificando..."
FAIL=0
if ! $DRY_RUN; then
  DISC="$(curl -s -o /dev/null -w "%{http_code}" "https://$DUCKDNS_DOMAIN/realms/liverpool/.well-known/openid-configuration" 2>/dev/null || echo 000)"
  [ "$DISC" = "200" ] && log "  discovery: OK (200)" || { log "  discovery: FAIL ($DISC)"; FAIL=1; }
  JWKS_COUNT="$(curl -s "https://$DUCKDNS_DOMAIN/realms/liverpool/protocol/openid-connect/certs" 2>/dev/null | jq '.keys | length' 2>/dev/null || echo 0)"
  [ "$JWKS_COUNT" = "2" ] && log "  JWKS: OK (2 claves)" || { log "  JWKS: FAIL ($JWKS_COUNT)"; FAIL=1; }
  curl -sI "https://$DUCKDNS_DOMAIN" 2>/dev/null | head -1 | grep -q 200 && log "  TLS: OK" || log "  TLS: verificar manualmente"
fi

# ── 12. Verificación end-to-end: pedidos-service + realm + clients (idempotente) ──
PEDIDOS_URL="https://pedidos-service-s4itbfamja-uc.a.run.app"
log "Verificando pedidos-service (health 200, identidad requerida)..."
if ! $DRY_RUN; then
  HEALTH_OK=false
  for _ in $(seq 1 30); do
    TOKEN="$(gcloud auth print-identity-token 2>/dev/null || true)"
    if [ -n "$TOKEN" ]; then
      CODE="$(curl -s -o /dev/null -w "%{http_code}" -H "Authorization: Bearer $TOKEN" "$PEDIDOS_URL/actuator/health" 2>/dev/null || echo 000)"
      if [ "$CODE" = "200" ]; then HEALTH_OK=true; break; fi
    fi
    sleep 10
  done
  if $HEALTH_OK; then log "  pedidos-service health: OK (200)"; else log "  pedidos-service health: FAIL"; FAIL=1; fi
fi

log "Verificando realm y clients de Keycloak (idempotente)..."
if ! $DRY_RUN; then
  if [ -z "${KC_ADMIN_PASSWORD:-}" ]; then
    # shellcheck source=secrets.sh
    . "$SCRIPT_DIR/secrets.sh" 2>/dev/null || true
    CFG_FILE="$KEYCLOAK_DIR_LOCAL/config/keycloak-config.yaml"
    if [ -f "$CFG_FILE" ] && command -v yq >/dev/null 2>&1; then
      mode=$(yq -r '.secrets.mode // ""' "$CFG_FILE" 2>/dev/null || echo "")
      [ -n "$mode" ] || mode="file"
      secrets_prepare "$mode" >/dev/null 2>&1 || true
    fi
  fi
  if [ -n "${KC_ADMIN_PASSWORD:-}" ]; then
    if bash "$SCRIPT_DIR/realm-apply.sh" --mode=none --host="$DUCKDNS_DOMAIN" >/dev/null 2>&1; then
      log "  realm liverpool + clients: OK (password grants verificados)"
    else
      log "  realm liverpool + clients: FAIL"
      FAIL=1
    fi
  else
    CODE="$(curl -s -o /dev/null -w "%{http_code}" "https://$DUCKDNS_DOMAIN/realms/liverpool/.well-known/openid-configuration" 2>/dev/null || echo 000)"
    if [ "$CODE" = "200" ]; then log "  realm liverpool discovery: OK (200)"; else log "  realm liverpool discovery: FAIL ($CODE)"; FAIL=1; fi
  fi
fi

# ── 13. Carga k6 opcional dentro de la ventana (K6_RUN=1) ─────────────────────
# La infraestructura es efímera: si se pide la carga, se corre aquí y se apaga
# con stack-down.sh al terminar. Sin K6_RUN=1 no se ejecuta nada.
if [ "${K6_RUN:-0}" = "1" ] && ! $DRY_RUN; then
  REPO_ROOT="$(cd "$SCRIPT_DIR/../../.." && pwd)"
  log "Ejecutando carga k6 contra pedidos-service..."
  K6_TOKEN="$(curl -s -X POST "https://$DUCKDNS_DOMAIN/realms/liverpool/protocol/openid-connect/token" \
    -d "client_id=pedidos-frontend" \
    -d "grant_type=password" \
    -d "username=${K6_USER:-admin}" \
    --data-urlencode "password=${KC_ADMIN_PASSWORD:-}" \
    -d "scope=openid pedidos:read pedidos:write" 2>/dev/null \
    | jq -r '.access_token // empty' 2>/dev/null || true)"
  if [ -z "$K6_TOKEN" ]; then
    log "  k6: FAIL (sin token OIDC de Keycloak; revisar KC_ADMIN_PASSWORD/K6_USER)"
    FAIL=1
  else
    K6_OUT_DIR="${K6_OUT_DIR:-/tmp/liverpool-challenge/k6-$(date +%y%m%d%H%M%S)}"
    mkdir -p "$K6_OUT_DIR"
    if BASE_URL="$PEDIDOS_URL" K6_TOKEN="$K6_TOKEN" K6_CLIENTE="${K6_CLIENTE:-CARGA-01}" \
       k6 run --out "json=$K6_OUT_DIR/k6.json" "$REPO_ROOT/k6/pedidos-carga.js"; then
      log "  k6: OK (resultados en $K6_OUT_DIR)"
    else
      log "  k6: FAIL (resultados en $K6_OUT_DIR)"
      FAIL=1
    fi
  fi
fi

if [ "$FAIL" -ne 0 ]; then
  fail "Verificación fallida. Revisar logs."
fi
if $DRY_RUN; then log "Dry-run terminado: nada se ha tocado."; else log "Stack arriba y verificado."; fi
