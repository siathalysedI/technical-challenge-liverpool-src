# frontend/ — Interfaz de operación

Aplicación en Vite, React y TypeScript: lista de pedidos con filtros y paginación,
y detalle con acciones habilitadas solo para las transiciones válidas del estado
actual.

Los tipos se derivan de `docs/03--CONTRATOS/openapi.yaml`; no se usa `any` y
`tsc --noEmit` es gate del build. El estado de servidor lo maneja TanStack Query:
caché por filtro, invalidación tras la mutación, bloqueo de doble envío y recarga
de la versión vigente ante un 409.

Pruebas de componentes y hooks con Vitest y Testing Library. El código llega en
los próximos commits.
