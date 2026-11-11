#!/usr/bin/env bash
# vm-env-from-gsm.sh — Prepara el entorno de Keycloak leyendo los secretos de Secret Manager.
# Corre DENTRO de la VM y no deja contraseñas en disco.
# Uso:
#   bash /opt/keycloak/vm-env-from-gsm.sh 'cd /opt/keycloak && docker compose up -d'
#   bash /opt/keycloak/vm-env-from-gsm.sh --check    (valida acceso a los 4 secretos; 0 = OK, 1 = fallo)
#
# shortcut: si se hace 'docker compose down/up' a mano hay que volver a pasar por este
# wrapper, porque el entorno vive en el proceso y no en un archivo.
set -euo pipefail

PROJECT="${GSM_PROJECT:-liverpool-princ-eng-exam}"
PREFIX="${GSM_PREFIX:-}"
KEYS="KC_ADMIN_PASSWORD KC_OPERADOR_PASSWORD KC_LECTOR_PASSWORD KC_DB_PASSWORD"
METADATA="http://metadata.google.internal/computeMetadata/v1/instance/service-accounts/default/token"
API="https://secretmanager.googleapis.com/v1/projects/$PROJECT/secrets"

fail() { echo "ERROR: $*" >&2; exit 1; }

# Lee una clave del JSON que llega por stdin; jq es opcional, python3 viene en la base del sistema.
json_get() {
  if command -v jq >/dev/null 2>&1; then
    jq -r ".$1 // empty"
  else
    python3 -c 'import json,sys
d = json.load(sys.stdin)
for k in sys.argv[1].split("."):
    d = d[k]
print(d or "")' "$1"
  fi
}

TOKEN=$(curl -sS -H 'Metadata-Flavor: Google' "$METADATA" | json_get access_token || true)
[ -n "$TOKEN" ] || fail "sin token del metadata server (la VM necesita una service account con acceso a Secret Manager)"

# Valor del secreto <prefijo>+<nombre>.
secret_value() {
  local body b64
  body=$(curl -sf -H "Authorization: Bearer $TOKEN" "$API/${PREFIX}$1/versions/latest:access") \
    || fail "no se pudo leer el secreto ${PREFIX}$1 del proyecto $PROJECT"
  b64=$(printf '%s' "$body" | json_get payload.data)
  [ -n "$b64" ] || fail "respuesta sin payload para el secreto ${PREFIX}$1"
  printf '%s' "$b64" | base64 -d
}

if [ "${1:-}" = "--check" ]; then
  for k in $KEYS; do
    v=$(secret_value "$k")
    echo "OK: ${PREFIX}$k (${#v} caracteres)"
  done
  exit 0
fi

[ "$#" -gt 0 ] || fail "falta el comando a ejecutar; ejemplo: 'cd /opt/keycloak && docker compose up -d'"
for k in $KEYS; do
  export "$k=$(secret_value "$k")"
done
export KC_HOSTNAME="${KC_HOSTNAME:-postings-challenges-liverpool-keycloak.duckdns.org}"

echo "Entorno de Keycloak cargado desde Secret Manager ($PROJECT)"
exec bash -c "$*"
