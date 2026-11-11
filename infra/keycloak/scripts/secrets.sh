#!/usr/bin/env bash
# secrets.sh — Contraseñas de Keycloak fuera del repositorio.
# Archivo local: ~/.config/liverpool-keycloak/secrets.env (directorio 700, archivo 600).
# Se carga con: source secrets.sh && secrets_prepare generate|existing
# Formato: CLAVE=valor, sin espacios ni comillas (el archivo se lee con source).

SECRETS_DIR="${LIVERPOOL_KC_SECRETS_DIR:-$HOME/.config/liverpool-keycloak}"
SECRETS_FILE="$SECRETS_DIR/secrets.env"
SECRETS_KEYS="KC_ADMIN_PASSWORD KC_OPERADOR_PASSWORD KC_LECTOR_PASSWORD KC_DB_PASSWORD"

secrets_fail() { echo "ERROR: $*" >&2; exit 1; }

# Primera ejecución: crea el archivo base con valores aleatorios. No sobrescribe.
secrets_generate() {
  [ -e "$SECRETS_FILE" ] && secrets_fail "$SECRETS_FILE ya existe. Usa --secrets=existing para reutilizarlo."
  mkdir -p "$SECRETS_DIR" && chmod 700 "$SECRETS_DIR"
  (
    umask 077
    {
      echo "# Contraseñas de Keycloak (challenge Liverpool). NO versionar."
      echo "# Edita los valores antes de levantar Keycloak y ejecuta con --secrets=existing."
      for k in $SECRETS_KEYS; do echo "$k=$(openssl rand -hex 16)"; done
    } > "$SECRETS_FILE"
  )
  echo "Archivo base generado: $SECRETS_FILE"
}

# Carga el archivo existente y valida que todas las claves tengan valor.
secrets_existing() {
  [ -f "$SECRETS_FILE" ] || secrets_fail "no existe $SECRETS_FILE. Ejecuta primero con --secrets=generate."
  chmod 600 "$SECRETS_FILE"
  set -a
  # shellcheck disable=SC1090
  . "$SECRETS_FILE"
  set +a
  for k in $SECRETS_KEYS; do
    eval "v=\${$k:-}"
    [ -n "$v" ] || secrets_fail "$k vacío en $SECRETS_FILE"
  done
  echo "Secretos cargados desde $SECRETS_FILE"
}

secrets_prepare() {
  case "$1" in
    generate) secrets_generate ;;
    existing) ;;
    *) secrets_fail "modo inválido: '$1' (usa generate o existing)" ;;
  esac
  secrets_existing
}
