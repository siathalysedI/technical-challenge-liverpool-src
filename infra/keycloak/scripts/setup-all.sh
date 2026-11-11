#!/usr/bin/env bash
# setup-all.sh — Automatiza TODO el setup de Keycloak en GCE
# Uso: ./setup-all.sh [--secrets=file|file-generate|gsm] [--realm-mode=rotate|recreate|none]
#                     [--skip-vm] [--skip-certbot] [--skip-realm]
#   file-generate: 1ª ejecución, crea ~/.config/liverpool-keycloak/secrets.env (default).
#   file:          usa el secrets.env que ya editaste (no regenera nada).
#   gsm:           lee las contraseñas de Secret Manager; la VM no recibe .env.
#   rotate / recreate / none: qué hacer con el realm liverpool ya vivo (default: rotate).
# Sin flags, los valores salen de config/keycloak-config.yaml; el flag siempre gana.
# Requisitos: gcloud CLI autenticado, yq, proyecto liverpool-princ-eng-exam
set -euo pipefail

# ── Configuración ──────────────────────────────────────────────
PROJECT="liverpool-princ-eng-exam"
REGION="us-central1"
ZONE=""
VM_NAME="keycloak-vm"
VM_SA_NAME="keycloak-vm-sa"
VM_SA_EMAIL="$VM_SA_NAME@$PROJECT.iam.gserviceaccount.com"
MACHINE_TYPE=""
IMAGE_FAMILY="ubuntu-2204-lts"
IMAGE_PROJECT="ubuntu-os-cloud"
IP_NAME="keycloak-ip"
FIREWALL_NAME="allow-keycloak"
SUBDOMAIN="postings-challenges-liverpool-keycloak"
DUCKDNS_DOMAIN="${SUBDOMAIN}.duckdns.org"
KEYCLOAK_DIR="/opt/keycloak"
CERTBOT_EMAIL="immi.drucocu@gmail.com"
FIRST_BOOT_TIMEOUT=500   # segundos (primer arranque ~440s)
READY_INTERVAL=10
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
KEYCLOAK_DIR_LOCAL="$(dirname "$SCRIPT_DIR")"

# ── Flags ──────────────────────────────────────────────────────
SKIP_VM=false
SKIP_CERTBOT=false
SKIP_REALM=false
SECRETS_MODE=""
REALM_MODE=""
for arg in "$@"; do
  case $arg in
    --secrets=*) SECRETS_MODE="${arg#--secrets=}" ;;
    --realm-mode=*) REALM_MODE="${arg#--realm-mode=}" ;;
    --skip-vm) SKIP_VM=true ;;
    --skip-certbot) SKIP_CERTBOT=true ;;
    --skip-realm) SKIP_REALM=true ;;
    *) echo "Unknown flag: $arg"; exit 1 ;;
  esac
done

# ── Selectores: flag CLI > config/keycloak-config.yaml > default ─
CONFIG_FILE="$KEYCLOAK_DIR_LOCAL/config/keycloak-config.yaml"
command -v yq >/dev/null 2>&1 || { echo "ERROR: falta yq para leer $CONFIG_FILE (brew install yq)"; exit 1; }
[ -f "$CONFIG_FILE" ] || { echo "ERROR: no existe $CONFIG_FILE"; exit 1; }
cfg() { yq -r ".$1 // \"\"" "$CONFIG_FILE"; }
SECRETS_MODE="${SECRETS_MODE:-$(cfg secrets.mode)}"
SECRETS_MODE="${SECRETS_MODE:-file-generate}"
REALM_MODE="${REALM_MODE:-$(cfg realm.mode)}"
# rotate fija las contraseñas de los tres usuarios sin borrar usuarios ni sesiones.
REALM_MODE="${REALM_MODE:-rotate}"
export SECRETS_GSM_PROJECT="${SECRETS_GSM_PROJECT:-$(cfg secrets.gsmProject)}"
export SECRETS_GSM_PREFIX="${SECRETS_GSM_PREFIX:-$(cfg secrets.gsmPrefix)}"
case "$REALM_MODE" in
  rotate|recreate|none) ;;
  *) echo "ERROR: modo de realm inválido: '$REALM_MODE' (rotate, recreate o none)"; exit 1 ;;
esac

# ── Infraestructura: flag/env > config/keycloak-config.yaml > default ─
ZONE="${ZONE:-$(cfg infra.zone)}"
ZONE="${ZONE:-us-central1-a}"
MACHINE_TYPE="${MACHINE_TYPE:-$(cfg infra.machineType)}"
MACHINE_TYPE="${MACHINE_TYPE:-e2-small}"

# shellcheck source=secrets.sh
. "$SCRIPT_DIR/secrets.sh"
secrets_prepare "$SECRETS_MODE"
export SECRETS_DELIVERY

# ── Helpers ────────────────────────────────────────────────────
log() { echo "[$(date +%H:%M:%S)] $*"; }
fail() { echo "ERROR: $*" >&2; exit 1; }
retry_ssh() {
  # Reintenta SSH hasta que conecte (BlockBlock puede bloquear intermitentemente)
  local max=5
  for i in $(seq 1 $max); do
    if gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" \
         --command="echo SSH_OK" >/dev/null 2>&1; then
      return 0
    fi
    log "SSH intento $i/$max fallido, esperando 15s..."
    sleep 15
  done
  fail "SSH no conecta después de $max intentos. Verificar BlockBlock / firewall."
}

# ── Paso 1: VM + IP estática ──────────────────────────────────
if [ "$SKIP_VM" = false ]; then
  log "=== PASO 1: Reservar IP estática ==="
  if ! gcloud compute addresses describe "$IP_NAME" --region="$REGION" --project="$PROJECT" >/dev/null 2>&1; then
    gcloud compute addresses create "$IP_NAME" --region="$REGION" --project="$PROJECT"
    log "IP creada"
  else
    log "IP ya existe"
  fi
  IP=$(gcloud compute addresses describe "$IP_NAME" --region="$REGION" --project="$PROJECT" --format='value(address)')
  log "IP estática: $IP"

  log "=== PASO 2: Crear VM ==="
  if [ "$SECRETS_MODE" = "gsm" ]; then
    # La VM lee Secret Manager en cada arranque: necesita SA propia y scope cloud-platform.
    if ! gcloud iam service-accounts describe "$VM_SA_EMAIL" --project="$PROJECT" >/dev/null 2>&1; then
      gcloud iam service-accounts create "$VM_SA_NAME" --project="$PROJECT" \
        --display-name="Keycloak VM (Secret Manager)"
      log "Service account creada: $VM_SA_EMAIL"
    else
      log "Service account ya existe: $VM_SA_EMAIL"
    fi
    if ! gcloud projects get-iam-policy "$PROJECT" \
           --flatten="bindings[].members" \
           --filter="bindings.role=roles/secretmanager.secretAccessor AND bindings.members=serviceAccount:$VM_SA_EMAIL" \
           --format="value(bindings.role)" 2>/dev/null | grep -q secretAccessor; then
      gcloud projects add-iam-policy-binding "$PROJECT" \
        --member="serviceAccount:$VM_SA_EMAIL" \
        --role="roles/secretmanager.secretAccessor" >/dev/null
      log "Rol roles/secretmanager.secretAccessor concedido a $VM_SA_EMAIL"
    else
      log "Rol roles/secretmanager.secretAccessor ya presente en $VM_SA_EMAIL"
    fi
    VM_IDENTITY=(--service-account="$VM_SA_EMAIL" --scopes=cloud-platform)
    VM_IDENTITY_LABEL="service account $VM_SA_EMAIL (scopes=cloud-platform)"
  else
    VM_IDENTITY=(--no-service-account --no-scopes)
    VM_IDENTITY_LABEL="sin service account (--no-service-account --no-scopes)"
  fi
  log "Identidad de la VM: $VM_IDENTITY_LABEL"
  if ! gcloud compute instances describe "$VM_NAME" --zone="$ZONE" --project="$PROJECT" >/dev/null 2>&1; then
    gcloud compute instances create "$VM_NAME" \
      --zone="$ZONE" --project="$PROJECT" \
      --machine-type="$MACHINE_TYPE" \
      --image-family="$IMAGE_FAMILY" --image-project="$IMAGE_PROJECT" \
      --tags=keycloak \
      --address="$IP" \
      "${VM_IDENTITY[@]}" \
      --metadata=enable-oslogin=TRUE
    log "VM creada"
  else
    log "VM ya existe"
    if [ "$SECRETS_MODE" = "gsm" ]; then
      # Cambiar la SA exige la instancia parada: se avisa, no se hace en caliente.
      log "AVISO: la VM ya existe; su service account NO se cambia en caliente. Si no puede leer Secret Manager, ejecuta:"
      log "  gcloud compute instances stop $VM_NAME --zone=$ZONE --project=$PROJECT"
      log "  gcloud compute instances set-service-account $VM_NAME --zone=$ZONE --project=$PROJECT --service-account=$VM_SA_EMAIL --scopes=cloud-platform"
      log "  gcloud compute instances start $VM_NAME --zone=$ZONE --project=$PROJECT"
    fi
  fi

  log "=== PASO 3: Firewall ==="
  if ! gcloud compute firewall-rules describe "$FIREWALL_NAME" --project="$PROJECT" >/dev/null 2>&1; then
    gcloud compute firewall-rules create "$FIREWALL_NAME" \
      --project="$PROJECT" --direction=INGRESS --priority=1000 \
      --network=default --action=ALLOW --rules=tcp:80,tcp:443 \
      --target-tags=keycloak
    log "Firewall creado"
  else
    log "Firewall ya existe"
  fi
fi

# ── Verificar SSH (NSS check) ─────────────────────────────────
log "=== Verificando SSH (NSS check) ==="
retry_ssh
log "SSH OK ✅"

# ── Paso 4: Instalar Docker ────────────────────────────────────
log "=== PASO 4: Instalar Docker ==="
gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" --command="
  if ! command -v docker >/dev/null 2>&1; then
    curl -fsSL https://get.docker.com | sudo sh
    sudo usermod -aG docker \$USER
    echo 'Docker instalado'
  else
    echo 'Docker ya instalado'
  fi
  docker --version
" 2>&1 | tail -5

# ── Paso 5: Copiar archivos a la VM ───────────────────────────
log "=== PASO 5: Copiar archivos a VM (secretos: $SECRETS_DELIVERY) ==="
gcloud compute scp "$KEYCLOAK_DIR_LOCAL/docker-compose.yml" "$KEYCLOAK_DIR_LOCAL/realm.json" \
  "$VM_NAME:$KEYCLOAK_DIR/" --zone="$ZONE" --project="$PROJECT" 2>&1 | tail -3
# El compose monta ./scripts/render-realm.sh dentro del contenedor; debe existir antes del up
gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" --command="mkdir -p $KEYCLOAK_DIR/scripts" 2>&1 | tail -1
gcloud compute scp "$SCRIPT_DIR/render-realm.sh" \
  "$VM_NAME:$KEYCLOAK_DIR/scripts/" --zone="$ZONE" --project="$PROJECT" 2>&1 | tail -3

if [ "$SECRETS_DELIVERY" = "env-file" ]; then
  # .env con las contraseñas: viaja por stdin de SSH, nunca como archivo temporal ni en la línea de comandos
  printf '%s\n' "KC_HOSTNAME=$DUCKDNS_DOMAIN" "KC_ADMIN_PASSWORD=$KC_ADMIN_PASSWORD" "KC_OPERADOR_PASSWORD=$KC_OPERADOR_PASSWORD" "KC_LECTOR_PASSWORD=$KC_LECTOR_PASSWORD" "KC_DB_PASSWORD=$KC_DB_PASSWORD" | gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" --command="umask 077; cat > $KEYCLOAK_DIR/.env" 2>&1 | tail -3
  env_mode=$(gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" --command="stat -c '%a' $KEYCLOAK_DIR/.env" 2>/dev/null | tr -d '[:space:]' || true)
  [ "$env_mode" = "600" ] || fail "$KEYCLOAK_DIR/.env quedó con permisos '$env_mode' (se esperaba 600)"
  log ".env en la VM con permisos 600"
else
  # Sin .env: la VM lee los secretos de Secret Manager en cada arranque.
  gcloud compute scp "$SCRIPT_DIR/vm-env-from-gsm.sh" "$VM_NAME:$KEYCLOAK_DIR/" --zone="$ZONE" --project="$PROJECT" 2>&1 | tail -3
  ts=$(date +%Y%m%d%H%M%S)
  stale=$(gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" --command="
    if [ -f $KEYCLOAK_DIR/.env ]; then
      mv $KEYCLOAK_DIR/.env $KEYCLOAK_DIR/.env.bak.$ts &&
        chmod 600 $KEYCLOAK_DIR/.env.bak.$ts &&
        echo $KEYCLOAK_DIR/.env.bak.$ts
    fi
  " 2>/dev/null | tail -1) || true
  if [ -n "$stale" ]; then
    log "AVISO: había un .env previo en la VM, se conservó como $stale"
  fi
fi

gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" --command="
  sudo mkdir -p $KEYCLOAK_DIR/certs
  sudo chown -R \$USER:\$USER $KEYCLOAK_DIR
" 2>&1 | tail -3

# ── Paso 6: Certbot (Let's Encrypt) ───────────────────────────
if [ "$SKIP_CERTBOT" = false ]; then
  log "=== PASO 6: Certbot Let's Encrypt ==="
  gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" --command="
    if ! command -v certbot >/dev/null 2>&1; then
      sudo apt-get update -qq && sudo apt-get install -y -qq certbot
    fi
    # Detener Keycloak temporalmente para puerto 80 libre
    cd $KEYCLOAK_DIR && docker compose down 2>/dev/null || true
    sudo certbot certonly --standalone -d $DUCKDNS_DOMAIN \
      --email $CERTBOT_EMAIL --agree-tos --non-interactive 2>&1 | tail -5
    # Copiar certs
    sudo cp /etc/letsencrypt/live/$DUCKDNS_DOMAIN/fullchain.pem $KEYCLOAK_DIR/certs/
    sudo cp /etc/letsencrypt/live/$DUCKDNS_DOMAIN/privkey.pem $KEYCLOAK_DIR/certs/
    sudo chown -R \$USER:\$USER $KEYCLOAK_DIR/certs
    # Deploy hook
    sudo tee /etc/letsencrypt/renewal-hooks/deploy/keycloak-reload.sh >/dev/null <<'HOOK'
#!/bin/bash
cp /etc/letsencrypt/live/$DUCKDNS_DOMAIN/fullchain.pem $KEYCLOAK_DIR/certs/
cp /etc/letsencrypt/live/$DUCKDNS_DOMAIN/privkey.pem $KEYCLOAK_DIR/certs/
cd $KEYCLOAK_DIR && docker compose restart keycloak
HOOK
    sudo chmod +x /etc/letsencrypt/renewal-hooks/deploy/keycloak-reload.sh
    # Cron
    (crontab -l 2>/dev/null | grep -v 'certbot renew'; echo '0 3 * * * certbot renew --quiet') | crontab -
    echo 'Certbot OK'
  " 2>&1 | tail -10
fi

# ── Paso 7: Levantar Keycloak ──────────────────────────────────
log "=== PASO 7: Levantar Keycloak (primer arranque ~440s) ==="
if [ "$SECRETS_DELIVERY" = "env-file" ]; then
  START_CMD="cd $KEYCLOAK_DIR && docker compose up -d --force-recreate"
else
  START_CMD="bash $KEYCLOAK_DIR/vm-env-from-gsm.sh 'cd $KEYCLOAK_DIR && docker compose up -d --force-recreate'"
fi
gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" --command="$START_CMD" 2>&1 | tail -5

# ── Paso 8: Esperar a que Keycloak esté listo ─────────────────
log "=== PASO 8: Esperando Keycloak (max ${FIRST_BOOT_TIMEOUT}s) ==="
elapsed=0
while [ $elapsed -lt $FIRST_BOOT_TIMEOUT ]; do
  status=$(gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" --command="
    curl -sS -o /dev/null -w '%{http_code}' https://${DUCKDNS_DOMAIN}/realms/master/.well-known/openid-configuration 2>/dev/null || echo 000
  " 2>/dev/null || echo "000")
  if [ "$status" = "200" ]; then
    log "Keycloak listo en ${elapsed}s ✅"
    break
  fi
  sleep $READY_INTERVAL
  elapsed=$((elapsed + READY_INTERVAL))
  log "  esperando... ${elapsed}s (status: $status)"
done
if [ $elapsed -ge $FIRST_BOOT_TIMEOUT ]; then
  fail "Keycloak no respondió en ${FIRST_BOOT_TIMEOUT}s. Verificar logs: docker logs keycloak-keycloak-1"
fi

# ── Paso 9: Verificación (curl) ───────────────────────────────
log "=== PASO 9: Verificación ==="
# NSS check
gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" --command="
  echo '--- NSS check ---'
  id admin 2>&1 || echo 'NSS: admin no encontrado (OS Login?)'
  getent passwd admin 2>&1 || echo 'getent: sin resultado'
  echo '--- OIDC Discovery ---'
  curl -sS https://${DUCKDNS_DOMAIN}/realms/liverpool/.well-known/openid-configuration | python3 -c 'import json,sys; d=json.load(sys.stdin); print(\"issuer:\", d[\"issuer\"]); print(\"jwks:\", d[\"jwks_uri\"])'
  echo '--- Realm public key ---'
  curl -sS https://${DUCKDNS_DOMAIN}/realms/liverpool | python3 -c 'import json,sys; d=json.load(sys.stdin); print(\"public_key present:\", \"public_key\" in d)'
" 2>&1 | tail -15

# Admin token (desde local: igual con .env en la VM que con Secret Manager)
log "--- Admin token y recursos del realm ---"
TOKEN=$(printf '%s' "$KC_ADMIN_PASSWORD" | python3 -c 'import sys,urllib.parse
print(urllib.parse.urlencode({"client_id":"admin-cli","username":"admin","password":sys.stdin.read(),"grant_type":"password"}))' \
  | curl -sS -X POST -H 'Content-Type: application/x-www-form-urlencoded' -d @- "https://${DUCKDNS_DOMAIN}/realms/master/protocol/openid-connect/token" \
  | python3 -c 'import json,sys; print(json.load(sys.stdin).get("access_token",""))')
[ -n "$TOKEN" ] || fail "no se obtuvo token de admin en https://${DUCKDNS_DOMAIN}"
log "Admin token OK (len=${#TOKEN})"
echo '--- Users ---'
curl -sS -H "Authorization: Bearer $TOKEN" "https://${DUCKDNS_DOMAIN}/admin/realms/liverpool/users" | python3 -c 'import json,sys; [print(u["username"]) for u in json.load(sys.stdin)]'
echo '--- Clients ---'
curl -sS -H "Authorization: Bearer $TOKEN" "https://${DUCKDNS_DOMAIN}/admin/realms/liverpool/clients" | python3 -c 'import json,sys; [print(c["clientId"]) for c in json.load(sys.stdin) if "pedidos" in c["clientId"]]'

# ── Paso 10: Modo de realm ────────────────────────────────────
if [ "$SKIP_REALM" = true ]; then
  log "=== PASO 10: Realm omitido (--skip-realm) ==="
else
  log "=== PASO 10: Realm liverpool (modo $REALM_MODE) ==="
  "$SCRIPT_DIR/realm-apply.sh" --mode="$REALM_MODE" --host="$DUCKDNS_DOMAIN"
fi

log "=== SETUP COMPLETO ==="
log "Keycloak URL: https://${DUCKDNS_DOMAIN}"
if [ "$SECRETS_DELIVERY" = "env-file" ]; then
  log "Admin panel: https://${DUCKDNS_DOMAIN}/admin/ (usuario admin; contraseña en $SECRETS_FILE)"
else
  log "Admin panel: https://${DUCKDNS_DOMAIN}/admin/ (usuario admin; contraseña en Secret Manager, proyecto $SECRETS_GSM_PROJECT)"
fi
log "Realm: liverpool"
log "OIDC issuer: https://${DUCKDNS_DOMAIN}/realms/liverpool"
log "JWKS: https://${DUCKDNS_DOMAIN}/realms/liverpool/protocol/openid-connect/certs"
log ""
log "JWT_ISSUER_URI para el backend = https://${DUCKDNS_DOMAIN}/realms/liverpool"
