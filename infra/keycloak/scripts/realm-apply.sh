#!/usr/bin/env bash
# realm-apply.sh — Aplica el modo de realm sobre el Keycloak vivo, desde la máquina local.
# Uso: ./realm-apply.sh [--mode=rotate|recreate|none] [--host=dominio]
#   KC_ADMIN_OLD_PASSWORD (opcional): contraseña anterior de admin, solo para la primera migración de contraseñas a Secret Manager.
#   rotate:   fija la contraseña de admin/operador/lector (conserva usuarios y sesiones)
#   recreate: borra el realm y deja que Keycloak lo reimporte desde realm.json
#   none:     no toca el realm
set -euo pipefail

HOST="postings-challenges-liverpool-keycloak.duckdns.org"
MODE="none"
for arg in "$@"; do
  case $arg in
    --mode=*) MODE="${arg#--mode=}" ;;
    --host=*) HOST="${arg#--host=}" ;;
    *) echo "Flag desconocida: $arg" >&2; exit 1 ;;
  esac
done

case "$MODE" in
  rotate|recreate|none) ;;
  *) echo "ERROR: modo de realm inválido: '$MODE' (usa rotate, recreate o none)" >&2; exit 1 ;;
esac

if [ "$MODE" = "none" ]; then
  echo "Modo de realm 'none': no se modifica el realm liverpool."
  exit 0
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
if [ -z "${KC_ADMIN_PASSWORD:-}" ]; then
  # shellcheck source=secrets.sh
  . "$SCRIPT_DIR/secrets.sh"
  # El modo de entrega lo manda config/keycloak-config.yaml.
  CFG_FILE="$(dirname "$SCRIPT_DIR")/config/keycloak-config.yaml"
  command -v yq >/dev/null 2>&1 || { echo "ERROR: falta yq para leer $CFG_FILE (brew install yq)" >&2; exit 1; }
  [ -f "$CFG_FILE" ] || { echo "ERROR: no existe $CFG_FILE" >&2; exit 1; }
  # 'file' solo si la clave secrets.mode falta o está vacía; un yq roto no se degrada a file.
  mode=$(yq -r '.secrets.mode // ""' "$CFG_FILE") \
    || { echo "ERROR: yq no pudo leer $CFG_FILE (¿instalación rota? brew install yq)" >&2; exit 1; }
  [ -n "$mode" ] || mode="file"
  secrets_prepare "$mode"
fi

VM_NAME="${KC_VM_NAME:-keycloak-vm}"
ZONE="${KC_ZONE:-us-central1-a}"
PROJECT="${KC_PROJECT:-liverpool-princ-eng-exam}"

fail() { echo "ERROR: $*" >&2; exit 1; }
secret_for() {
  case "$1" in
    admin) printf '%s' "$KC_ADMIN_PASSWORD" ;;
    operador) printf '%s' "$KC_OPERADOR_PASSWORD" ;;
    lector) printf '%s' "$KC_LECTOR_PASSWORD" ;;
  esac
}

# Grant de password; el secreto entra por stdin para no quedar en la lista de procesos.
token_for() { # $1=realm  $2=client_id  $3=usuario
  python3 -c 'import sys,urllib.parse
print(urllib.parse.urlencode({"client_id":sys.argv[2],"username":sys.argv[3],"password":sys.stdin.read(),"grant_type":"password"}))' "$@" \
    | curl -sS -X POST -H 'Content-Type: application/x-www-form-urlencoded' -d @- \
        "https://$HOST/realms/$1/protocol/openid-connect/token" \
    | python3 -c 'import json,sys; print(json.load(sys.stdin).get("access_token",""))'
}

# Token de admin del realm master. KC_BOOTSTRAP_ADMIN_PASSWORD solo aplica al primer
# arranque: si la contraseña ya cambió (migración a Secret Manager) y el token sale
# vacío, se rota la del usuario admin con KC_ADMIN_OLD_PASSWORD y se reintenta.
admin_token() {
  local t t_old id code
  t=$(secret_for admin | token_for master admin-cli admin)
  if [ -z "$t" ] && [ -n "${KC_ADMIN_OLD_PASSWORD:-}" ]; then
    echo "AVISO: la contraseña de admin cambió; se rota con KC_ADMIN_OLD_PASSWORD" >&2
    t_old=$(printf '%s' "$KC_ADMIN_OLD_PASSWORD" | token_for master admin-cli admin)
    [ -n "$t_old" ] || fail "KC_ADMIN_OLD_PASSWORD no vale para el usuario admin en https://$HOST"
    id=$(curl -sS -H "Authorization: Bearer $t_old" "https://$HOST/admin/realms/master/users?username=admin" \
      | python3 -c 'import json,sys; d=json.load(sys.stdin); print(d[0]["id"] if d else "")')
    [ -n "$id" ] || fail "el usuario admin no existe en el realm master"
    code=$(secret_for admin \
      | python3 -c 'import json,sys; print(json.dumps({"type":"password","value":sys.stdin.read(),"temporary":False}))' \
      | curl -sS -o /dev/null -w '%{http_code}' -X PUT \
          -H "Authorization: Bearer $t_old" -H 'Content-Type: application/json' -d @- \
          "https://$HOST/admin/realms/master/users/$id/reset-password")
    [ "$code" = "204" ] || fail "reset-password de admin devolvió HTTP $code"
    t=$(secret_for admin | token_for master admin-cli admin)
  fi
  [ -n "$t" ] || fail "no se obtuvo token de admin en https://$HOST"
  printf '%s' "$t"
}

user_id() { # $1=usuario
  curl -sS -H "Authorization: Bearer $TOKEN" "https://$HOST/admin/realms/liverpool/users?username=$1" \
    | python3 -c 'import json,sys; d=json.load(sys.stdin); print(d[0]["id"] if d else "")'
}

rotate() {
  local u p id code body
  TOKEN=$(admin_token)
  [ -n "$TOKEN" ] || fail "no se obtuvo token de admin en https://$HOST"
  for u in admin operador lector; do
    p=$(secret_for "$u")
    id=$(user_id "$u")
    [ -n "$id" ] || fail "el usuario $u no existe en el realm liverpool"
    body=$(printf '%s' "$p" | python3 -c 'import json,sys; print(json.dumps({"type":"password","value":sys.stdin.read(),"temporary":False}))')
    code=$(curl -sS -o /dev/null -w '%{http_code}' -X PUT \
      -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -d "$body" \
      "https://$HOST/admin/realms/liverpool/users/$id/reset-password")
    [ "$code" = "204" ] || fail "reset-password de $u devolvió HTTP $code"
    echo "Contraseña de $u actualizada"
  done
}

restart_keycloak() {
  local cmd="cd /opt/keycloak && docker compose restart keycloak"
  if [ "${SECRETS_DELIVERY:-env-file}" = "gsm" ]; then
    cmd="bash /opt/keycloak/vm-env-from-gsm.sh '$cmd'"
  fi
  gcloud compute ssh "$VM_NAME" --zone="$ZONE" --project="$PROJECT" --command="$cmd" 2>&1 | tail -3
}

wait_realm() {
  local elapsed=0 code
  while [ "$elapsed" -lt 300 ]; do
    code=$(curl -sS -o /dev/null -w '%{http_code}' "https://$HOST/realms/liverpool/.well-known/openid-configuration" || true)
    if [ "$code" = "200" ]; then
      echo "Realm liverpool disponible tras ${elapsed}s"
      return 0
    fi
    sleep 10
    elapsed=$((elapsed + 10))
  done
  fail "el realm liverpool no respondió en 300s (revisa: docker logs keycloak-keycloak-1)"
}

recreate() {
  local code
  TOKEN=$(admin_token)
  [ -n "$TOKEN" ] || fail "no se obtuvo token de admin en https://$HOST"
  code=$(curl -sS -o /dev/null -w '%{http_code}' -X DELETE -H "Authorization: Bearer $TOKEN" \
    "https://$HOST/admin/realms/liverpool")
  case "$code" in
    204) echo "Realm liverpool eliminado" ;;
    404) echo "El realm liverpool no existía" ;;
    *) fail "no se pudo eliminar el realm (HTTP $code)" ;;
  esac
  restart_keycloak
  wait_realm
}

# El modo se considera aplicado solo si los tres usuarios obtienen token real.
verify_users() {
  local u t
  for u in admin operador lector; do
    t=$(secret_for "$u" | token_for liverpool pedidos-frontend "$u")
    [ -n "$t" ] || fail "password grant de $u falló en realms/liverpool (client pedidos-frontend)"
    echo "Password grant OK: $u (token de ${#t} caracteres)"
  done
}

case "$MODE" in
  rotate) rotate ;;
  recreate) recreate ;;
esac
verify_users
