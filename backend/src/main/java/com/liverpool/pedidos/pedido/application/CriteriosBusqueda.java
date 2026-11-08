package com.liverpool.pedidos.pedido.application;

import com.liverpool.pedidos.pedido.domain.EstadoPedido;

import java.time.Instant;

/**
 * Criterios de la búsqueda del contrato (GET /pedidos): cliente obligatorio —es el
 * eje del índice y de la shard key propuesta—, estado y rango de creadoEn opcionales.
 */
public record CriteriosBusqueda(String clienteId, EstadoPedido estado, Instant fechaDesde, Instant fechaHasta) {

    public CriteriosBusqueda {
        if (clienteId == null || clienteId.isBlank()) {
            throw new IllegalArgumentException("la búsqueda exige clienteId");
        }
        if (fechaDesde != null && fechaHasta != null && fechaDesde.isAfter(fechaHasta)) {
            throw new IllegalArgumentException("fechaDesde no puede seguir a fechaHasta");
        }
    }
}
