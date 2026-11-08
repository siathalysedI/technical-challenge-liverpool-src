package com.liverpool.pedidos.pedido.domain.evento;

import com.liverpool.pedidos.pedido.domain.Canal;
import com.liverpool.pedidos.pedido.domain.EstadoPedido;
import com.liverpool.pedidos.pedido.domain.LineaPedido;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Alta del pedido con estado CREADO. Lleva la instantánea que la creación produjo:
 * notificaciones, inventario y tiendas la consuman sin volver a leer el pedido.
 */
public final class PedidoCreado extends EventoDeDominio {

    public static final String TIPO = "PedidoCreado";

    private final String clienteId;
    private final Canal canal;
    private final EstadoPedido estado;
    private final String tiendaId;
    private final List<LineaPedido> lineas;

    public PedidoCreado(String pedidoId, long version, Instant ocurrioEn,
                        String clienteId, Canal canal, EstadoPedido estado,
                        String tiendaId, List<LineaPedido> lineas) {
        super(pedidoId, version, ocurrioEn);
        this.clienteId = Objects.requireNonNull(clienteId, "PedidoCreado necesita clienteId");
        this.canal = Objects.requireNonNull(canal, "PedidoCreado necesita canal");
        this.estado = Objects.requireNonNull(estado, "PedidoCreado necesita estado");
        this.tiendaId = tiendaId;
        this.lineas = Collections.unmodifiableList(new ArrayList<>(lineas));
    }

    @Override
    public String tipoEvento() {
        return TIPO;
    }

    public String clienteId() {
        return clienteId;
    }

    public Canal canal() {
        return canal;
    }

    public EstadoPedido estado() {
        return estado;
    }

    /** Tienda de recogida cuando aplica; nula si el pedido no es para retirar. */
    public String tiendaId() {
        return tiendaId;
    }

    public List<LineaPedido> lineas() {
        return lineas;
    }
}
