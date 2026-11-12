# Guía de setup de Keycloak

Guía operativa para levantar, bajar y mantener el stack de Keycloak del challenge. Los scripts viven en `infra/keycloak/scripts/`.

## Por qué los secretos van en variables de entorno

El host de la VM ya es de confianza: quien puede ejecutar Docker en ella equivale a root, así que un fichero `.env` con las contraseñas no añade seguridad real — solo añade un fichero que hay que proteger y rotar por separado.

Por eso el modo por defecto es `gsm` (Secret Manager): las contraseñas no viven en disco ni en el repositorio. El contenedor las recibe como `${env.X}` y `render-realm.sh` las sustituye dentro del contenedor al arrancar. Un `docker compose up` a mano **no es válido** en modo `gsm`: siempre se usa `vm-env-from-gsm.sh`, que es lo que hace `stack-up.sh`.

## Scope amplio, permiso mínimo

GCP no ofrece un scope OAuth específico para Secret Manager, así que el service account de la VM lleva `cloud-platform` (el scope más amplio). El control real está en el rol de IAM, que es solo `secretAccessor`: lectura de secretos, nada más. No hay permiso de escritura, borrado ni gestión.

La migración a Workload Identity Federation (WIF) queda para la propuesta de cierre (P18).

## Scripts disponibles

| Script | Qué hace |
|---|---|
| `setup-all.sh` | Creación completa desde cero (VM, red, certificado, realm). |
| `stack-up.sh` | Sube el stack y verifica (discovery, JWKS, grants, TLS). |
| `stack-down.sh` | Baja el stack sin destruir nada (para VM; IP efímera se libera sola). |
| `stack-status.sh` | Tabla de estado + coste estimado + drift. |
| `net-sync.sh` | Publica la IP efímera en DuckDNS y Atlas. |
| `firewall-ssh-ip.sh` | Gestiona la regla SSH (`apply`/`add`/`remove`/`list`/`reset`). |
| `teardown-keycloak.sh` | Destruye todo (solo con `--force`). |
| `realm-apply.sh` | Aplica el realm (`rotate`/`recreate`/`none`). |
| `status-keycloak.sh` | Estado del servicio Keycloak. |
| `verify-nss.sh` | Verifica NSS/certificados. |

## Coste estimado

| Estado | ≈/mes |
|---|---|
| Encendido (e2-small + disco + NAT) | ≈$15 |
| Parado (IP efímera liberada) | ≈$3 |
| `--all` (solo disco) | ≈$2 |

## IP de la VM

- Al **bajar** (`stack-down.sh`): la VM se para y la reserva estática `keycloak-ip` se desconecta y se libera (reservada parada cobra ~$7/mes). La reserva se puede recrear; la VM no se borra.
- Al **subir** (`stack-up.sh`): si la VM no tiene IP externa, `net-sync.sh` le añade un acceso efímero (`external-nat`), y publica esa IP en DuckDNS y Atlas.
- Las entradas de Atlas que no son gestionadas (NAT estático, etc.) no se tocan: solo se añade y quita la entrada `keycloak-vm (auto)`.

## Orden de `stack-up.sh` (corregido)

1. Preflight de allowlist SSH: si la IP pública de tu equipo no está en `network.sshAllowedCidrs`, la añade con `firewall-ssh-ip.sh add`.
2. Arranca la VM y obtiene su IP **sin publicarla**.
3. Preflight SSH con reintentos. Si SSH falla, **no** se toca DuckDNS ni Atlas.
4. Publica la IP en DuckDNS y Atlas.
5. Arranca Keycloak con `vm-env-from-gsm.sh` y verifica discovery, JWKS y TLS.

## Editar la allowlist SSH

`firewall-ssh-ip.sh add|remove <CIDR>` edita solo la línea de la lista en `keycloak-config.yaml`, sin reformatear el archivo, y reaplica la regla de GCP.
