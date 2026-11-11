#!/usr/bin/env bash
# teardown-keycloak.sh — Destruye Keycloak (VM, firewall, IP)
# Uso: ./teardown-keycloak.sh [--keep-ip] [--force]
set -euo pipefail

PROJECT="liverpool-princ-eng-exam"
REGION="us-central1"
ZONE="us-central1-a"
VM_NAME="keycloak-vm"
IP_NAME="keycloak-ip"
FIREWALL_NAME="allow-keycloak"

KEEP_IP=false
FORCE=false
for arg in "$@"; do
  case $arg in
    --keep-ip) KEEP_IP=true ;;
    --force) FORCE=true ;;
    *) echo "Unknown flag: $arg"; exit 1 ;;
  esac
done

if [ "$FORCE" = false ]; then
  echo "Esto destruirá la VM keycloak-vm y el firewall allow-keycloak."
  echo "Usa --force para confirmar, o --keep-ip para conservar la IP estática."
  exit 1
fi

echo "=== Destruyendo VM ==="
gcloud compute instances delete "$VM_NAME" --zone="$ZONE" --project="$PROJECT" --quiet 2>&1 | tail -3

echo "=== Destruyendo firewall ==="
gcloud compute firewall-rules delete "$FIREWALL_NAME" --project="$PROJECT" --quiet 2>&1 | tail -3

if [ "$KEEP_IP" = false ]; then
  echo "=== Liberando IP estática ==="
  gcloud compute addresses delete "$IP_NAME" --region="$REGION" --project="$PROJECT" --quiet 2>&1 | tail -3
else
  echo "=== IP estática conservada (--keep-ip) ==="
fi

echo "=== Teardown completo ==="
echo "Nota: el certificado Let's Encrypt expira automáticamente."
echo "Para recrear: ./setup-all.sh"
