import type { Estado } from '../api/pedidos'

/**
 * Máquina de estados del contrato: CREADO → PAGADO → EN_PREPARACION →
 * LISTO_PARA_RECOGER → ENTREGADO, y CANCELADO desde CREADO o PAGADO.
 */
const MAQUINA = {
  CREADO: ['PAGADO', 'CANCELADO'],
  PAGADO: ['EN_PREPARACION', 'CANCELADO'],
  EN_PREPARACION: ['LISTO_PARA_RECOGER'],
  LISTO_PARA_RECOGER: ['ENTREGADO'],
  ENTREGADO: [],
  CANCELADO: [],
} satisfies Record<Estado, readonly Estado[]>

/** Los seis estados del enum, en orden de ciclo de vida. */
export const ESTADOS = Object.keys(MAQUINA) as Estado[]

/** Destinos accionables desde la UI: CREADO es inicial y nunca destino. */
export const DESTINOS = ESTADOS.filter((e) => e !== 'CREADO')

export function transicionesValidas(estado: Estado): readonly Estado[] {
  return MAQUINA[estado]
}

/** Nombre de la acción que lleva al estado destino. */
export const LABEL_ACCION: Record<Estado, string> = {
  CREADO: 'Creado',
  PAGADO: 'Pagar',
  EN_PREPARACION: 'Preparar',
  LISTO_PARA_RECOGER: 'Marcar listo para recoger',
  ENTREGADO: 'Entregar',
  CANCELADO: 'Cancelar',
}
