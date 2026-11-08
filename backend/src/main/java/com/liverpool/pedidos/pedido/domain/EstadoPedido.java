package com.liverpool.pedidos.pedido.domain;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Estados del ciclo de vida del pedido y la única máquina de transiciones
 * autorizada por el contrato (openapi.yaml):
 * CREADO → PAGADO → EN_PREPARACION → LISTO_PARA_RECOGER → ENTREGADO,
 * con CANCELADO alcanzable solo desde CREADO o PAGADO. Cualquier otra arista
 * se rechaza; ENTREGADO y CANCELADO son finales.
 */
public enum EstadoPedido {

    CREADO,
    PAGADO,
    EN_PREPARACION,
    LISTO_PARA_RECOGER,
    ENTREGADO,
    CANCELADO;

    private static final Map<EstadoPedido, Set<EstadoPedido>> TRANSICIONES_PERMITIDAS = Map.of(
            CREADO, EnumSet.of(PAGADO, CANCELADO),
            PAGADO, EnumSet.of(EN_PREPARACION, CANCELADO),
            EN_PREPARACION, EnumSet.of(LISTO_PARA_RECOGER),
            LISTO_PARA_RECOGER, EnumSet.of(ENTREGADO),
            ENTREGADO, Collections.emptySet(),
            CANCELADO, Collections.emptySet()
    );

    public boolean puedeIrA(EstadoPedido destino) {
        return TRANSICIONES_PERMITIDAS.get(this).contains(destino);
    }
}
