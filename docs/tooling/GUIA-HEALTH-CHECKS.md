# Guía: Health Checks en Cloud Run (Startup / Liveness / Readiness)

## Tipos de Probes en Cloud Run

| Probe | Cuándo se usa | Comportamiento si falla |
|-------|---------------|-------------------------|
| **Startup** | Solo al arrancar el contenedor | Reinicia el contenedor (hasta `max_surge`) |
| **Liveness** | Periódico durante la vida | Mata y reinicia la instancia |
| **Readiness** | Periódico durante la vida | Quita tráfico de la instancia (no la mata) |

## TCP vs HTTP

| Tipo | Ventajas | Desventajas |
|------|----------|-------------|
| **TCP** | Simple, no requiere código app | Solo verifica que el puerto escucha; no sabe si la app está lista |
| **HTTP** | Verifica lógica real (DB, cache, deps) | Requiere endpoint en la app; latencia añadida |

**Recomendación:** HTTP a `/actuator/health` para Spring Boot.

## Configuración en Terraform (cloud-run.tf)

```hcl
# Startup probe - HTTP a actuator health
startup_probe {
  http_get {
    path = "/actuator/health"
    port = 8080
  }
  initial_delay_seconds = 10
  period_seconds        = 10
  timeout_seconds       = 5
  failure_threshold     = 24  # 240s total = 24 * 10s
}

# Liveness probe - HTTP a actuator health (liveness)
liveness_probe {
  http_get {
    path = "/actuator/health/liveness"
    port = 8080
  }
  initial_delay_seconds = 60
  period_seconds        = 30
  timeout_seconds       = 5
  failure_threshold     = 3
}

# Readiness probe - HTTP a actuator health (readiness)
readiness_probe {
  http_get {
    path = "/actuator/health/readiness"
    port = 8080
  }
  initial_delay_seconds = 10
  period_seconds        = 10
  timeout_seconds       = 5
  failure_threshold     = 3
}
```

## Spring Boot Actuator Config (application-cloud.yml)

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info
  endpoint:
    health:
      show-details: always
      probes:
        enabled: true
```

Esto expone:
- `GET /actuator/health` - combined (startup)
- `GET /actuator/health/liveness` - liveness probe
- `GET /actuator/health/readiness` - readiness probe

## Timeouts y Valores Recomendados

| Parámetro | Valor | Razón |
|-----------|-------|-------|
| `initial_delay_seconds` (startup) | 10 | Dar tiempo a JVM + Spring a iniciar |
| `period_seconds` (startup) | 10 | Balance entre detección rápida y carga |
| `failure_threshold` (startup) | 24 | 240s total - cubre cold start Spring Boot |
| `timeout_seconds` | 5 | HTTP request timeout razonable |

## Troubleshooting Común

| Síntoma | Causa probable | Solución |
|---------|----------------|----------|
| Startup probe timeout | Spring tarda >240s | Subir `failure_threshold` o `initial_delay` |
| Liveness kills healthy app | Probe path wrong | Verificar `/actuator/health/liveness` expuesto |
| Readiness flapping | DB connection pool agotado | Revisar HikariCP config, `management.health.db.enabled` |
| 404 en /actuator/health | Actuator no en classpath | Agregar `spring-boot-starter-actuator` |

## Verificación Manual

```bash
# Ver probes configurados en Cloud Run
gcloud run services describe pedidos-backend --region=us-central1 --format="value(template.spec.containers[0].startupProbe.httpGet.path)"

# Test endpoint directo (si acceso a red)
curl -v https://<service-url>/actuator/health
```
