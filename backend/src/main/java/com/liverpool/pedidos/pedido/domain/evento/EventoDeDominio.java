package com.liverpool.pedidos.pedido.domain.evento;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Envoltorio común de todo evento de pedido, espejo del esquema Envelope de
 * asyncapi.yaml: eventoId único para deduplicar, pedidoId como unidad de orden,
 * la versión del agregado en el momento del suceso y el instante en que ocurrió,
 * no cuando se publicó. Los eventos son inmutables.
 */
public abstract class EventoDeDominio {

    private final String eventoId;
    private final String pedidoId;
    private final long version;
    private final Instant ocurrioEn;

    protected EventoDeDominio(String pedidoId, long version, Instant ocurrioEn) {
        this.eventoId = UUID.randomUUID().toString();
        this.pedidoId = Objects.requireNonNull(pedidoId, "el evento necesita pedidoId");
        if (version < 1) {
            throw new IllegalArgumentException("la versión del evento debe ser al menos 1: " + version);
        }
        this.version = version;
        this.ocurrioEn = Objects.requireNonNull(ocurrioEn, "el evento necesita ocurrioEn");
    }

    /** Nombre del tipo según el contrato: PedidoCreado o EstadoCambiado. */
    public abstract String tipoEvento();

    public String eventoId() {
        return eventoId;
    }

    public String pedidoId() {
        return pedidoId;
    }

    public long version() {
        return version;
    }

    public Instant ocurrioEn() {
        return ocurrioEn;
    }
}
