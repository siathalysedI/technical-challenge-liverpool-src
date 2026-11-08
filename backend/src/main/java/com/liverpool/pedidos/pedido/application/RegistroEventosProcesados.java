package com.liverpool.pedidos.pedido.application;

import java.time.Instant;
import java.util.Optional;

/**
 * Puerto del registro de eventos ya procesados (ADR-003): el adaptador lo resuelve
 * con una colección Mongo con TTL. Dedupe por eventoId y control de orden por
 * pedido con la versión del agregado.
 */
public interface RegistroEventosProcesados {

    boolean visto(String eventoId);

    /** Última versión procesada para este pedido, si el consumidor ya lo conoce. */
    Optional<Long> ultimaVersionProcesada(String pedidoId);

    void marcar(String eventoId, String pedidoId, long version, Instant cuando);
}
