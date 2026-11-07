# Estrategia de liberación — Cloud Run con tiendas operando

Premisa: este servicio atiende tiendas físicas. Una liberación nunca puede cortar el flujo de mostrador, y en Buen Fin un error cuesta clientes en fila. Por eso el despliegue es aditivo (revisiones que coexisten) y el avance del tráfico se gana con métricas, no con fe.

## Revisiones y división de tráfico

Cloud Run conserva cada versión desplegada como revisión independiente; el tráfico se reparte entre revisiones sin reiniciar nada. La secuencia estándar de una liberación a producción:

1. El pipeline construye la imagen, la publica en Artifact Registry y despliega la revisión nueva **sin tráfico** (`--no-traffic` con una etiqueta de revisión legible, p. ej. `rev-2026-11-07`).
2. **Canary 10 %** — ventana de observación de 30 minutos.
3. **Canary 50 %** — ventana de observación de 30 minutos.
4. **100 %** — la revisión anterior queda activa como destino de rollback inmediato.

En cada ventana se verifican, sobre la revisión nueva y contra los SLOs de 10--SLOS.md:

- p95 de `GET /pedidos` ≤ 400 ms y p95 de `PATCH /pedidos/{id}/estado` ≤ 500 ms.
- Tasa de 5xx por debajo del 0,1 % del tráfico de la revisión (409/422 no cuentan: son regla de negocio, no falla).
- Atraso del relay de outbox sin crecimiento anormal y cola del dead-letter `pedidos-evento-dlq` estable.
- Sin patrones nuevos en logs de error por `pedidoId` correlacionado.

## Criterios de parada

Cualquiera de estos detiene el avance y dispara la vuelta atrás, sin discusión en comité:

- 5xx ≥ 1 % sostenido 5 minutos en la revisión nueva.
- p95 por encima del SLO durante 10 minutos seguidos.
- Eventos que no llegan al broker o pendientes de outbox en crecimiento mientras hay tráfico en la revisión nueva (señal de que el cambio rompió el lazo transaccional del ADR-003).
- Saturación de CPU/memoria con instancia al máximo y cola de requests.

## Rollback

- Inmediato y sin reconstruir nada: `gcloud run services update-traffic` regresa el porcentaje a la revisión anterior. Es operación de segundos, ejecutable desde el pipeline o a mano con el runbook.
- **No hay revert de schema.** La forma `Pedido → documento` está diseñada para que las dos revisiones convivan en la misma colección: los campos nuevos son opcionales con default de lectura, la escritura condicionada por `version` no cambia de semántica y los eventos evolucionan de forma aditiva (los consumidores ignoran campos que no conocen). La regla para el equipo: **agregar, no renombrar, no reconvertir tipos**; un cambio incompatible exige migración en dos fases documentada en un ADR nuevo, jamás un revert de emergencia.
- Por eso la revisión vieja sigue siendo válida después del despliegue: el rollback solo mueve tráfico.

## Temporada alta

- Congelamiento de cambios sobre el servicio desde una semana antes del Buen Fin hasta el cierre del periodo: solo pasan correcciones, con canary completo y visto bueno del responsable del servicio.
- Si el presupuesto de error del mes está por debajo del 50 % (ver 10--SLOS.md), la siguiente liberación duplica sus ventanas de observación.
- La palanca de `min-instances = 1` se activa antes de la ventana crítica, como cambio de configuración aislado y medido, no mezclado con una liberación de código.

## Ambientes con el mismo Terraform

Dev y producción se aprovisionan con el mismo módulo de `infra/terraform`, diferenciados solo por archivo de variables (`envs/dev.tfvars`, `envs/prod.tfvars`) y estado remoto por ambiente. La diferencia es de postura, no de código: en dev la revisión nueva recibe 100 % directo en cada merge; en producción corre el canary completo de arriba. La misma imagen, promovida por digest, llega a ambos ambientes: se prueba una vez, se configura por entorno.

## Referencias

- Documentación de Cloud Run sobre revisiones y división de tráfico.
- Patrón de despliegue progresivo y presupuesto de error: Google SRE Workbook.
