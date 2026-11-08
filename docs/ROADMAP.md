# Roadmap

Qué viene para este servicio, en dos horizontes: lo que queda antes de cerrar
la entrega y lo que sigue después, con la deuda técnica que ya está identificada.

## Corto plazo — antes de cerrar la entrega

1. **Panel de la demo.** Guion de la revisión en vivo: arquitectura en dos
   minutos, creación de pedido con `Idempotency-Key`, cambio de estado con
   versión, y el evento cruzando Pub/Sub hacia el consumidor.
2. **Verificación final.** Suite completa con el gate de cobertura (`TESTCONTAINERS_RYUK_DISABLED=true`
   bajo podman, por el motivo documentado en `docs/07--CI-CD/PIPELINE.md`),
   `tsc --noEmit` y lint de contratos. Sin verde real no hay entrega.
3. **Despliegue vivo.** `terraform apply` contra el proyecto, primer push de
   imagen por el pipeline, y división de tráfico canario llevada a producción
   con la ventana de observación.
4. **Evidencias.** Corrida corta de k6 contra Cloud Run dentro de la capa
   gratuita, con p50/p95 y al menos un cuello de botella diagnosticado y
   corregido (arranque en frío o índice faltante), y la alerta de 5xx
   disparada una vez con su runbook ejecutado a mano.

## Mediano plazo — después de la entrega

- **Helm charts** para el despliegue de la aplicación sobre Kubernetes/GKE,
  como alternativa evaluada a Terraform puro cuando el ciclo de release de la
  app es más frecuente que el de la infraestructura. Ver `MEJORAS.md`.
- **Sanitización de librerías del backend**: recorte del `pom.xml` a lo que el
  grafo de dependencias usa de verdad, para bajar superficie de CVEs y tiempo
  de arranque. Ver `MEJORAS.md`.
- **Optimización del frontend**: *code splitting* por ruta, carga diferida de
  la vista de detalle y presupuesto de tamaño de bundle en el pipeline.
- **Pruebas de contrato automatizadas** entre este servicio y sus consumidores
  (Pact o Spring Cloud Contract), hoy sustituidas por el gate de deriva de
  tipos contra el OpenAPI.
- **Ambientes dev/prod con el mismo Terraform** mediante `tfvars` por
  ambiente y estado separado, replicando lo que ya está documentado en
  `docs/08--OPS-PERFORMANCE/TERRAFORM.md`.

## Deuda técnica identificada

| # | Deuda | Dónde se ve | Impacto | Corrección propuesta |
|---|-------|-------------|---------|---------------------|
| 1 | `.DS_Store` locales | repositorio de trabajo en macOS | ruido en `git status`, riesgo de subir basura | `.gitignore` con el patrón y limpieza puntual; el archivo nunca se commitea |
| 2 | Retraso del relay del outbox sin alerta | `OutboxRelay` publica por lotes; no hay métrica de pendientes | un evento atascado se nota primero en tienda | métrica de entradas sin enviar + alerta por umbral y por antigüedad (va en el dashboard pendiente) |
| 3 | `money` como `number` `format: double` en el contrato | `docs/03--CONTRATOS/openapi.yaml` (campos de importe) | el dominio usa centavos exactos (`Money` sobre `BigDecimal`), pero el JSON viaja en flotante: riesgo de redondeo en consumidores | contrato a entero de centavos o cadena, con regeneración de tipos y prueba de contrato |
| 4 | Falso verde vectorial de ryuk | Testcontainers + podman en macOS: ryuk falla, Docker se marca no disponible y las 16 IT se saltan con `BUILD SUCCESS` | CI local en verde sin haber ejecutado integración | el pipeline en Linux no está expuesto; endurecer el perfil local para que *skips* fallen el build (`failIfNoTests` / aserción de tests ejecutados) |

Ninguna de las cuatro bloquea la entrega; las tres primeras tienen corrección
pequeña y acotada. La cuarta está mitigada con el comando del runbook y
merezce el endurecimiento cuando el servicio pase a un equipo con CI propia.
