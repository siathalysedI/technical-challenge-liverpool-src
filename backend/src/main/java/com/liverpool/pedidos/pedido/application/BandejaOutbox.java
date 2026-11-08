package com.liverpool.pedidos.pedido.application;

import java.time.Instant;
import java.util.List;

/**
 * Lectura y marcado de la colección pedidos_outbox (docs/architecture/08--MODELO-MONGO.md).
 * La escritura del evento junto al cambio vive en PublicadorOutbox; esta bandeja es
 * la vista del relay: pendientes, marcado al confirmar el broker, conteo de reintentos
 * y poda de lo ya publicado fuera de la ventana de retención.
 */
public interface BandejaOutbox {

    List<RegistroOutbox> pendientes(int limite);

    void marcado(String id, Instant cuando);

    void reintentoFallido(String id);

    /** Borra solo publicados con creadoEn anterior al corte; los pendientes nunca se tocan. */
    void podarPublicadosAntesDe(Instant corte);
}
