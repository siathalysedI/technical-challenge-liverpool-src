# Guía: Proceso de ejecución de scripts de Keycloak

Guía operativa que define **qué script ejecutar, en qué momento y en qué orden** para levantar, verificar y apagar el stack de Keycloak del challenge. Complementa `GUIA-KEYCLOAK-SETUP.md` (qué hace cada script) con el **proceso completo**.

Los scripts viven en `infra/keycloak/scripts/` (ruta absoluta: `/Users/dragon/temp/coding/projects/others/job-search/261101/liverpool/challenges/technical-challenge-liverpool-src/infra/keycloak/scripts/`).

## Infraestructura efímera (R38)

La infraestructura del challenge es **efímera**: se enciende un momento, se ejecutan las verificaciones, y se apaga. No hay un "production environment" separado. La VM Keycloak NO permanece encendida. Toda verificación/prueba se ejecuta **dentro de la ventana del script** (stack-up → verificación → stack-down).

## Fase 0 — Setup inicial (una sola vez)

Solo la primera vez que se crea el entorno. No se repite salvo que se destruya todo.

| Paso | Script (ruta completa) | Qué hace |
|---|---|---|
| 1 | `infra/keycloak/scripts/setup-all.sh` | Creación completa desde cero: VM, red, certificado TLS, realm, clients, usuarios. |
| 2 | `infra/keycloak/scripts/stack-status.sh` | Verifica que todo está arriba y muestra coste estimado. |

```bash
cd /Users/dragon/temp/coding/projects/others/job-search/261101/liverpool/challenges/technical-challenge-liverpool-src
bash infra/keycloak/scripts/setup-all.sh
bash infra/keycloak/scripts/stack-status.sh
```

## Fase 1 — Encendido (cada vez que se necesita Keycloak)

Se ejecuta cada vez que se necesita Keycloak encendido para verificaciones, k6, demos o pruebas.

| Paso | Script / Comando | Qué hace |
|---|---|---|
| 1 | `bash infra/keycloak/scripts/stack-up.sh` | Sube VM, publica IP en DuckDNS+Atlas, arranca Keycloak, verifica discovery/JWKS/TLS/health/realm/clients. |
| 1a | `K6_RUN=1 bash infra/keycloak/scripts/stack-up.sh` | Además ejecuta k6 dentro de la ventana (token OIDC, seed CARGA-01, resultados en /tmp). |
| 1b | `bash infra/keycloak/scripts/stack-up.sh --dry-run` | Simula sin tocar nada. |
| 2 | `bash infra/keycloak/scripts/stack-status.sh` | Verifica estado + coste estimado + drift. |

```bash
cd /Users/dragon/temp/coding/projects/others/job-search/261101/liverpool/challenges/technical-challenge-liverpool-src
bash infra/keycloak/scripts/stack-up.sh
# Con k6:
K6_RUN=1 bash infra/keycloak/scripts/stack-up.sh
```

### Orden interno de `stack-up.sh`

1. **Preflight H1** — IP pública del operador en allowlist SSH (añade si falta).
2. **Type de máquina** — cambia si difiere del configurado.
3. **NAT** — recrea si no existe.
4. **Arrancar VM** — obtiene IP real SIN publicarla.
5. **Preflight H4** — SSH debe funcionar antes de publicar DNS/Atlas.
6. **Publicar IP** — DuckDNS + Atlas (net-sync.sh).
7. **Esperar propagación DNS** — 30s.
8. **Arrancar Keycloak** — vm-env-from-gsm.sh + docker compose up.
9. **Esperar readiness** — hasta 500s.
10. **Verificar certificado TLS** — certbot renew.
11. **Verificación completa** — discovery 200, JWKS 2 claves, TLS OK.
12. **Verificación e2e** — pedidos-service health 200 + realm/clients (idempotente).
13. **k6 opcional** — solo si `K6_RUN=1`.

## Fase 2 — Verificación (dentro de la ventana del script)

`stack-up.sh` ya verifica automáticamente:

| Verificación | Criterio de éxito |
|---|---|
| Discovery | HTTP 200 en `https://duckdns/realms/liverpool/.well-known/openid-configuration` |
| JWKS | 2 claves en `https://duckdns/realms/liverpool/protocol/openid-connect/certs` |
| TLS | Certificado válido |
| pedidos-service health | HTTP 200 en `/actuator/health` (con identity token) |
| Realm + clients | realm `liverpool` + client `pedidos-frontend` verificados (password grants) |
| k6 (si K6_RUN=1) | p95_busqueda < 400ms, p95_estado < 500ms, http_failure < 0.01 |

### Verificación manual

```bash
# Discovery
curl -s -o /dev/null -w "%{http_code}" https://postings-challenges-liverpool-keycloak.duckdns.org/realms/liverpool/.well-known/openid-configuration

# Health pedidos-service (requiere identity token)
TOKEN=$(gcloud auth print-identity-token)
curl -s -H "Authorization: Bearer $TOKEN" https://pedidos-service-s4itbfamja-uc.a.run.app/actuator/health

# Estado del stack
bash infra/keycloak/scripts/stack-status.sh
```

## Fase 3 — Apagado (SIEMPRE al terminar)

**Obligatorio al terminar** (R38: infraestructura efímera). No dejar la VM encendida.

| Paso | Script / Comando | Qué hace |
|---|---|---|
| 1 | `bash infra/keycloak/scripts/stack-down.sh` | Para contenedores, VM, libera IP, limpia Atlas. |
| 1a | `bash infra/keycloak/scripts/stack-down.sh --keep-ip` | Mantiene IP estática (~$7/mes). |
| 1b | `bash infra/keycloak/scripts/stack-down.sh --release-nat` | Libera NAT (ahorra ~$5/mes). |
| 1c | `bash infra/keycloak/scripts/stack-down.sh --all` | Libera todo (IP + NAT). |
| 2 | `bash infra/keycloak/scripts/stack-status.sh` | Verifica que todo está parado. |

```bash
cd /Users/dragon/temp/coding/projects/others/job-search/261101/liverpool/challenges/technical-challenge-liverpool-src
bash infra/keycloak/scripts/stack-down.sh
bash infra/keycloak/scripts/stack-status.sh
```

### Orden interno de `stack-down.sh`

1. **Parar contenedores** — docker compose stop + verificar con docker compose ps.
2. **Parar la VM** — gcloud compute instances stop.
3. **IP estática** — desconecta y libera la reserva (a menos que `--keep-ip`).
4. **Atlas** — elimina entrada "keycloak-vm (auto)" de la allowlist.
5. **NAT** — elimina solo si `--release-nat` o `--all`.

## Fase 4 — Mantenimiento (cuando sea necesario)

| Script (ruta completa) | Cuándo ejecutar |
|---|---|
| `infra/keycloak/scripts/net-sync.sh` | Si la IP cambió (dentro de stack-up automático o manual). |
| `infra/keycloak/scripts/firewall-ssh-ip.sh add <CIDR>` | Si la IP del operador cambió. |
| `infra/keycloak/scripts/realm-apply.sh --mode=rotate` | Si se necesita recrear/rotar realm o clients. |
| `infra/keycloak/scripts/teardown-keycloak.sh --force` | Solo para destruir todo (irreversible). |
| `infra/keycloak/scripts/verify-nss.sh` | Para verificar NSS/certificados. |
| `infra/keycloak/scripts/status-keycloak.sh` | Estado del servicio Keycloak. |

## Diagrama de flujo

```mermaid
flowchart TD
  A[Setup inicial] -->|una vez| B[setup-all.sh]
  B --> C[stack-status.sh]
  C --> D{Necesitas Keycloak?}
  D -->|Sí| E[stack-up.sh]
  E -->|K6_RUN=1| F[k6 dentro de ventana]
  E --> G[Verificación auto]
  G --> H[stack-down.sh]
  H --> I[stack-status.sh]
  D -->|No| J[Fin]
  K[Mantenimiento] --> L[net-sync.sh / firewall-ssh-ip.sh / realm-apply.sh]
```

## Resumen: cuándo ejecutar cada script

| Script | Cuándo | Frecuencia |
|---|---|---|
| `setup-all.sh` | Solo una vez, al crear el entorno. | Una vez |
| `stack-up.sh` | Cada vez que se necesita Keycloak encendido. | Por sesión |
| `stack-up.sh --dry-run` | Para simular sin tocar nada. | Cuando se quiera |
| `K6_RUN=1 stack-up.sh` | Para ejecutar k6 dentro de la ventana. | Por sesión |
| `stack-down.sh` | SIEMPRE al terminar (R38). | Por sesión |
| `stack-status.sh` | Para verificar estado y coste. | Cuando se quiera |
| `net-sync.sh` | Si la IP cambió. | Cuando sea necesario |
| `firewall-ssh-ip.sh` | Si la IP del operador cambió. | Cuando sea necesario |
| `realm-apply.sh` | Si se necesita recrear/rotar realm o clients. | Cuando sea necesario |
| `teardown-keycloak.sh --force` | Solo para destruir todo. | Irreversible |
| `verify-nss.sh` | Para verificar NSS/certificados. | Cuando sea necesario |
| `status-keycloak.sh` | Estado del servicio Keycloak. | Cuando sea necesario |

## Coste estimado

| Estado | ≈/mes |
|---|---|
| Encendido (e2-small + disco + NAT) | ≈$15 |
| Parado (IP efímera liberada) | ≈$3 |
| Solo disco (--all) | ≈$2 |

## Nota sobre R38 (infraestructura efímera)

La VM Keycloak NO permanece encendida. Se enciende un momento, se ejecutan las verificaciones dentro de esa ventana, y se apaga con `stack-down.sh`. Ninguna prueba puede asumir recursos encendidos de forma persistente. El conector Serverless VPC Access está descartado (no está en el requerimiento).
