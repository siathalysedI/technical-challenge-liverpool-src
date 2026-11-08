# specs/

Los contratos canónicos del servicio viven en `docs/03--CONTRATOS/`: `openapi.yaml`
para la API REST y `asyncapi.yaml` para los eventos. Son la fuente de verdad y se
publicaron antes que el código.

En esta carpeta solo se dejan productos derivados para el consumo (esquemas,
stubs y tipos), nunca copias de los YAML: duplicar un contrato abre la puerta a
que dos versiones diverjan.
