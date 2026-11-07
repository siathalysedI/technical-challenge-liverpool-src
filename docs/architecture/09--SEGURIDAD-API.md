# Seguridad del borde de API — OIDC, validación y secretos

Diseño de seguridad del servicio de pedidos en Cloud Run. Alineado al OpenAPI (esquema `oidc`, scopes `pedidos:read`/`pedidos:write`) y al principio 7 de [01](./01--PRINCIPIOS-MISION-VISION.md): seguridad y secretos por diseño, no al final. Un retailer con datos de pago no trata esto como fase final.

## Flujo OIDC

```mermaid
sequenceDiagram
  participant U as Usuario (app/web)
  participant IdP as Identity Platform / IdP de Liverpool
  participant LB as Cloud Load Balancer
  participant CR as Servicio de pedidos (Cloud Run)
  U->>IdP: autenticación (authorizationCode)
  IdP-->>U: id_token + access_token (JWT)
  U->>LB: REST con Authorization: Bearer <access_token>
  LB->>CR: request con el bearer
  CR->>CR: valida JWT localmente contra las claves del IdP (JWKS)
  CR->>CR: exige scope y aplica regla de dominio
```

El token de acceso es un JWT firmado por el IdP. La validación en Cloud Run es **sin llamada síncrona al IdP por petición**: el servicio descarga y cachea el JWKS del emisor y verifica en local:

- **Firma** con la clave pública del emisor esperado.
- **`iss`**: emisor que declaramos (Identity Platform o el IdP de Liverpool).
- **`aud`**: la audiencia debe ser el clientId de este servicio.
- **`exp`/`nbf`**: vigencia; un token vencido se rechaza con 401.
- **`scope`**: se comprueba el scope requerido por la operación (abajo).

Si el JWT no pasa, la petición no llega al dominio: se responde 401 (sin credencial) o 403 (credencial válida sin scope) con `application/problem+json`. La validación vive en un filtro/`SecurityFilterChain` del adaptador REST; el dominio no conoce JWT ni HTTP.

## Scopes

| Scope | Habilita | Operaciones |
|---|---|---|
| `pedidos:read` | Consultar | `GET /pedidos/{id}`, `GET /pedidos` |
| `pedidos:write` | Crear y cambiar estado | `POST /pedidos`, `PATCH /pedidos/{id}/estado` |

Principio de permiso mínimo: un lector de operación no recibe `pedidos:write`; un servicio interno que integra el POS usa su identidad de workload con `clientCredentials` y solo los scopes que necesita. El claim de rol de operación, si el IdP lo emite, se asienta sobre el scope, no en lugar de él: el scope autoriza la acción, el rol aporta el contexto.

## Validación de entrada

Dos capas, en orden, ninguna sustituye a la otra:

1. **Bean Validation en los DTOs** (`@Valid`, `@NotNull`, `@Size`, `@Min`, `@Positive`, patrones): rechaza forma y rangos en el borde, antes de tocar el dominio. `cantidad ≥ 1`, `precio ≥ 0`, `lineas` no vacío, `Idempotency-Key` entre 16 y 128 caracteres. Falla → 400 con el detalle por campo en `Problema.errores`.
2. **Reglas de dominio** después: lo que no es válido aunque el JSON esté bien formado. La transición de estado pedida debe existir en la máquina de estados autorizada (si no, 422); `tiendaId` es obligatoria cuando el pedido es para recoger; el `versionEsperada` debe coincidir para poder escribir (si no, 409). Estas reglas viven en el agregado `Pedido`, no en anotaciones.

La validación de dominio **no se delega a la base de datos ni al front**: un payload que esquive la UI pasa por Bean Validation y por el dominio igualmente. La entrada es hostil por definición.

## Secretos: solo Secret Manager

- Ningún valor secreto (URI de Atlas con credenciales, service account JSON, seed de cifrado, secretos de OIDC) entra en el repositorio ni en la imagen. Cero `.env` con valores reales, cero llaves en `application.yml`.
- Se leen de **Secret Manager** y se inyectan a Cloud Run como variables de entorno (`secretEnvVars` declaradas en Terraform). La aplicación lee `MONGO_URI` de una variable; no sabe si vino de Secret Manager o del entorno local.
- Las **service accounts son de permiso mínimo**: el servicio tiene `secretVersionAccessor` sobre sus secretos, `publisher` en su tópico, y nada más. El relay tiene `subscriber` de outbox y `publisher`; no lee secretos de OIDC. El pipeline se autentica con Workload Identity Federation, no con un JSON de credenciales en el repo.
- Las cadenas de conexión distintas (local, dev, prod) son referencias a un secreto por ambiente, nunca un secreto copiado.

## Límites de payload y de tasa

- **Payload:** techo explícito al cuerpo de `POST /pedidos` (tamaño máximo y número máximo de líneas) y al `size` de paginación (≤ 100), declarados en el contrato. Un cliente no puede hacer que el servicio acepte un pedido de diez mil líneas o una página de un millón.
- **Tasa:** límites por identidad (subject del token) para crear y para cambiar estado; los reintentos legítimos de idempotencia no cuentan como abuso, pero un flood de `POST` con claves distintas sí se frena. Los 429 se devuelven con `Retry-After`. La capa gratuita de Cloud Run y la cuota de Atlas hacen de techo natural en la corrida de evaluación; se configura igual para no descubrir el límite bajo carga real.

## Amenaza y mitigación

El vector más relevante para un servicio de pedidos es **Broken Access Control** (OWASP A01): que un usuario lea o modifique pedidos de otro cliente, o cambie un estado sin permiso. La mitigación combina scope por operación con **autorización a nivel de objeto**: toda lectura/escritura de `Pedido` verifica que el subject del token puede tocar ese pedido (dueño o rol de operación habilitado), no solo que tenga `pedidos:read`. Le siguen **Injection** (A03) —contenida usando el driver tipado de Mongo y nunca concatenando el query desde el cliente— y **Failures on Security** por concurrencia/antireplay, resueltos con `Idempotency-Key` y `version` optimista para que un reenvío o una carrera no dupliquen un cobro ni salten un estado. El diseño asume que el borde autenticado puede ser manipulado: por eso la regla de negocio y la autorización de objeto se re-ejecutan dentro del servicio, no se confían al canal.
