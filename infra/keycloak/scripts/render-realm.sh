#!/bin/sh
# render-realm.sh — Resuelve los placeholders ${env.*} del realm antes del import.
# Keycloak 26.0 no sustituye esas variables en el JSON: si no se renderiza,
# el realm queda con la contraseña literal. Se ejecuta dentro del contenedor
# (entrypoint) y recibe el `command:` del compose como argumentos.
set -e

for v in KC_ADMIN_PASSWORD KC_OPERADOR_PASSWORD KC_LECTOR_PASSWORD; do
  eval "val=\$$v"
  [ -n "$val" ] || { echo "ERROR: falta $v en el entorno; no se renderiza el realm" >&2; exit 1; }
  # Limitación: sed no interpreta \, & ni | en el valor de reemplazo. Si alguna
  # contraseña los necesitara, hay que escaparlos antes de la sustitución.
  case "$val" in
    *'\'* | *'&'* | *'|'*) echo "ERROR: $v contiene caracteres no admitidos (\\, &, |)" >&2; exit 1 ;;
  esac
done

TPL=/opt/keycloak/realm-template.json
OUT=/opt/keycloak/data/import/realm.json
mkdir -p "$(dirname "$OUT")"
sed -e "s|\${env.KC_ADMIN_PASSWORD}|${KC_ADMIN_PASSWORD}|g" \
    -e "s|\${env.KC_OPERADOR_PASSWORD}|${KC_OPERADOR_PASSWORD}|g" \
    -e "s|\${env.KC_LECTOR_PASSWORD}|${KC_LECTOR_PASSWORD}|g" \
    "$TPL" > "$OUT"
# Solo root/owner del archivo: el realm renderizado lleva contraseñas en claro.
chmod 600 "$OUT"
exec /opt/keycloak/bin/kc.sh "$@"
