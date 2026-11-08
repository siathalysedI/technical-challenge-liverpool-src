package com.liverpool.pedidos.pedido.domain.evento;

import com.liverpool.pedidos.pedido.domain.EstadoPedido;

import java.time.Instant;
import java.util.Objects;

/**
 * Transición concreta de estado. Se llevan ambos estados para que el consumidor
 * no dependa del que recuerda (asyncapi.yaml, mensaje EstadoCambiado).
 */
public final class EstadoCambiado extends EventoDeDominio {

    public static final String TIPO = "EstadoCambiado";

    private final EstadoPedido estadoAnterior;
    private final EstadoPedido estadoNuevo;

    public EstadoCambiado(String pedidoId, long version, Instant ocurrioEn,
                          EstadoPedido estadoAnterior, EstadoPedido estadoNuevo) {
        super(pedidoId, version, ocurrioEn);
        this.estadoAnterior = Objects.requireNonNull(estadoAnterior, "falta el estado anterior");
        this.estadoNuevo = Objects.requireNonNull(estadoNuevo, "falta el estado nuevo");
    }

    @Override
    public String tipoEvento() {
        return TIPO;
    }

    public EstadoPedido estadoAnterior() {
        return estadoAnterior;
    }

    public EstadoPedido estadoNuevo() {
        return estadoNuevo;
    }
}
