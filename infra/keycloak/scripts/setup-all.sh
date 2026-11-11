#!/usr/bin/env bash
# setup-all.sh — Automatiza TODO el setup de Keycloak en GCE
# Uso: ./setup-all.sh --secrets=generate|existing [--skip-vm] [--skip-certbot] [--skip-realm]
#   generate: 1ª ejecución, crea ~/.config/liverpool-keycloak/secrets.env con valores aleatorios.
#   existing: usa el secrets.env que ya editaste (no regenera nada).
# Requisitos: gcloud CLI autenticado, proyecto liverpool-princ-eng-exam
set -euo pipefail

# ── Configuración ──────────────────────────────────────────────
PROJECT="liverpool-princ-eng-exam"
REGION="us-central1"
ZONE="us-central1-a"
VM_NAME="keycloak-vm"
MACHINE_TYPE="e2-micro"
IMAGE_FAMILY="ubuntu-2204-lts"
IMAGE_PROJECT="ubuntu-os-cloud"
IP_NAME="keycloak-ip"
FIREWALL_NAME="allow-keycloak"
SUBDOMAIN="postings-challenges-liverpool-keycloak"
DUCKDNS_DOMAIN="${SUBDOMAIN}.duckdns.org"
KEYCLOAK_DIR="/opt/keycloak"
CERTBOT_EMAIL="immi.drucocu@gmail.com"
FIRST_BOOT_TIMEOUT=500   # segundos (primer arranque ~440s)
SUBSEQUENT_BOOT_TIMEOUT=180  # segundos (~131s)
READY_INTERVAL=10
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
KEYCLOAK_DIR_LOCAL="$(dirname "$SCRIPT_DIR")"

# ── Flags ──────────────────────────────────────────────────────
SKIP_VM=false
SKIP_CERTBOT=false
SKIP_REALM=false
SECRETS_MODE=""
for arg in "$@"; do
  case $arg in
    --secrets=*) SECRETS_MODE="${arg#--secrets=}" ;;
    --skip-vm) SKIP_VM=true ;;
    --skip-certbot) SKIP_CERTBOT=true ;;
    --skip-realm) SKIP_REALM=true ;;
    *) echo "Unknown flag: $arg"; exit 1 ;;
  esac
done

[ -n "$SECRETS_MODE" ] || { echo 'Falta --secrets=generate|existing'; exit 1; }
# shellcheck source=secrets.sh
. "$SCRIPT_DIR/secrets.sh"
secrets_prepare "$SECRETS_MODE"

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
  if ! gcloud compute instances describe "$VM_NAME" --zone="$ZONE" --project="$PROJECT" >/dev/null 2>&1; then
    gcloud compute instances create "$VM_NAME" \
      --zone="$ZONE" --project="$PROJECT" \
      --machine-type="$MACHINE_TYPE" \
      --image-family="$IMAGE_FAMILY" --image-project="$IMAGE_PROJECT" \
      --tags=keycloak \
      --address="$IP" \
      --no-service-account --no-scopes \
      --metadata=enable-oslogin=TRUE
    log "VM creada"
  else
    log "VM ya existe"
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
log "=== PASO 5: Copiar archivos a VM ==="
gcloud compute scp --recurse "$KEYCLOAK_DIR_LOCAL/docker-compose.yml" "$KEYCLOAK_DIR_LOCAL/realm.json" \
  "$VM_NAME:$KEYCLOAK_DIR/" --zone="$ZONE" --project="$PROJECT" 2>&1 | tail -3
# .env con las contraseñas: viaja por stdin de SSH, nunca como archivo temporal ni en la línea de comandos
printf '%s\n' "KC_HOSTNAME=$DUCKDNS_DOMAIN" "KC_ADMIN_PASSWORD=$KC_ADMIN_PASSWORD" "KC_OPERADOR_PASSWORD=$KC_OPERADOR_PASSWORD" "KC_LECTOR_PASSWORD=$KC_LECTOR_PASSWORD" "KC_DB_PASSWORD=$KC_DB_PASSWORD" | gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" --command="umask 077; cat > $KEYCLOAK_DIR/.env" 2>&1 | tail -3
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
gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" --command="
  cd $KEYCLOAK_DIR
  docker compose up -d
  echo 'Containers iniciados'
" 2>&1 | tail -5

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

# Admin token
gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" --command="
  . $KEYCLOAK_DIR/.env
  TOKEN=\$(curl -sS -X POST https://${DUCKDNS_DOMAIN}/realms/master/protocol/openid-connect/token -d 'client_id=admin-cli' -d 'username=admin' -d "password=\$KC_ADMIN_PASSWORD" -d 'grant_type=password' | python3 -c 'import json,sys;print(json.load(sys.stdin).get(\"access_token\",\"\"))')
  if [ -z \"\$TOKEN\" ]; then echo 'FAIL: no admin token'; exit 1; fi
  echo \"Admin token OK (len=\${#TOKEN})\"
  echo '--- Users ---'
  curl -sS -H \"Authorization: Bearer \$TOKEN\" https://${DUCKDNS_DOMAIN}/admin/realms/liverpool/users | python3 -c 'import json,sys; [print(u[\"username\"]) for u in json.load(sys.stdin)]'
  echo '--- Clients ---'
  curl -sS -H \"Authorization: Bearer \$TOKEN\" https://${DUCKDNS_DOMAIN}/admin/realms/liverpool/clients | python3 -c 'import json,sys; [print(c[\"clientId\"]) for c in json.load(sys.stdin) if \"pedidos\" in c[\"clientId\"]]'
" 2>&1 | tail -15

log "=== SETUP COMPLETO ==="
log "Keycloak URL: https://${DUCKDNS_DOMAIN}"
log "Admin panel: https://${DUCKDNS_DOMAIN}/admin/ (usuario admin; contraseña en $SECRETS_FILE)"
log "Realm: liverpool"
log "OIDC issuer: https://${DUCKDNS_DOMAIN}/realms/liverpool"
log "JWKS: https://${DUCKDNS_DOMAIN}/realms/liverpool/protocol/openid-connect/certs"
log ""
log "JWT_ISSUER_URI para el backend = https://${DUCKDNS_DOMAIN}/realms/liverpool"
