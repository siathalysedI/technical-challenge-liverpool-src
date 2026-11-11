#!/usr/bin/env bash
# secrets.sh — Contraseñas de Keycloak fuera del repositorio.
# Archivo local: ~/.config/liverpool-keycloak/secrets.env (directorio 700, archivo 600).
# Se carga con: source secrets.sh && secrets_prepare file|file-generate|gsm
# Formato: CLAVE=valor, sin espacios ni comillas (el archivo se lee con source).
#
# SECRETS_DELIVERY indica cómo llegan los secretos a la VM:
#   env-file -> /opt/keycloak/.env con permisos 600
#   gsm      -> la VM los lee de Secret Manager; no hay archivo en disco
set -euo pipefail

SECRETS_DIR="${LIVERPOOL_KC_SECRETS_DIR:-$HOME/.config/liverpool-keycloak}"
SECRETS_FILE="$SECRETS_DIR/secrets.env"
SECRETS_KEYS="KC_ADMIN_PASSWORD KC_OPERADOR_PASSWORD KC_LECTOR_PASSWORD KC_DB_PASSWORD"
SECRETS_GSM_PROJECT="${SECRETS_GSM_PROJECT:-liverpool-princ-eng-exam}"
SECRETS_GSM_PREFIX="${SECRETS_GSM_PREFIX:-}"
SECRETS_DELIVERY="${SECRETS_DELIVERY:-env-file}"

secrets_fail() { echo "ERROR: $*" >&2; exit 1; }

# Comprueba que las cuatro claves tengan valor. Informa clave y origen, nunca el valor.
secrets_validate() {
  local origin="$1" k v
  for k in $SECRETS_KEYS; do
    eval "v=\${$k:-}"
    [ -n "$v" ] || secrets_fail "$k vacío (origen: $origin)"
    echo "  $k: ${#v} caracteres"
  done
}

# Primera ejecución: crea el archivo base con valores aleatorios. No sobrescribe.
secrets_generate() {
  [ -e "$SECRETS_FILE" ] && secrets_fail "$SECRETS_FILE ya existe. Usa --secrets=file para reutilizarlo."
  mkdir -p "$SECRETS_DIR" && chmod 700 "$SECRETS_DIR"
  (
    umask 077
    {
      echo "# Contraseñas de Keycloak (challenge Liverpool). NO versionar."
      echo "# Edita los valores antes de levantar Keycloak y ejecuta con --secrets=file."
      for k in $SECRETS_KEYS; do echo "$k=$(openssl rand -hex 16)"; done
    } > "$SECRETS_FILE"
  )
  echo "Archivo base generado: $SECRETS_FILE"
}

# Carga el archivo existente y valida que todas las claves tengan valor.
secrets_existing() {
  [ -f "$SECRETS_FILE" ] || secrets_fail "no existe $SECRETS_FILE. Ejecuta primero con --secrets=file-generate."
  chmod 600 "$SECRETS_FILE"
  set -a
  # shellcheck disable=SC1090
  . "$SECRETS_FILE"
  set +a
  echo "Secretos cargados desde $SECRETS_FILE"
  secrets_validate "$SECRETS_FILE"
}

# Lee las cuatro claves de Secret Manager y las exporta al proceso. No escribe archivos.
secrets_load_gsm() {
  command -v gcloud >/dev/null 2>&1 || secrets_fail "gcloud no está instalado y es necesario para leer Secret Manager"
  local k name v
  for k in $SECRETS_KEYS; do
    name="${SECRETS_GSM_PREFIX}$k"
    v=$(gcloud secrets versions access latest --secret="$name" --project="$SECRETS_GSM_PROJECT") \
      || secrets_fail "no se pudo leer el secreto '$name' del proyecto $SECRETS_GSM_PROJECT (¿existe y la sesión de gcloud sigue activa?)"
    export "$k=$v"
  done
  echo "Secretos cargados desde Secret Manager (proyecto $SECRETS_GSM_PROJECT)"
  secrets_validate "gsm:$SECRETS_GSM_PROJECT"
}

# Resuelve los secretos según el modo y fija SECRETS_DELIVERY para quien consume este módulo.
secrets_prepare() {
  local mode="${1:-}"
  case "$mode" in
    file|file-generate|gsm) ;;
    existing) echo "AVISO: 'existing' está obsoleto, se interpreta como 'file'" >&2; mode="file" ;;
    generate) echo "AVISO: 'generate' está obsoleto, se interpreta como 'file-generate'" >&2; mode="file-generate" ;;
    *) secrets_fail "modo de secretos inválido: '$mode' (usa file, file-generate o gsm)" ;;
  esac

  case "$mode" in
    gsm)
      SECRETS_DELIVERY=gsm
      secrets_load_gsm
      ;;
    file)
      SECRETS_DELIVERY=env-file
      secrets_existing
      ;;
    file-generate)
      SECRETS_DELIVERY=env-file
      [ -e "$SECRETS_FILE" ] || secrets_generate
      secrets_existing
      ;;
  esac
}
