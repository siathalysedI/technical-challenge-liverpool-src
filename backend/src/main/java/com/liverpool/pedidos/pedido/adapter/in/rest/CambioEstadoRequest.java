package com.liverpool.pedidos.pedido.adapter.in.rest;

import com.liverpool.pedidos.pedido.domain.EstadoPedido;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * PATCH /pedidos/{id}/estado (CambioEstado): destino y la versión que el llamador
 * leyó. Sin versión no hay concurrencia optimista posible, así que es obligatoria.
 */
public record CambioEstadoRequest(

        @NotNull
        EstadoPedido estado,

        @NotNull
        @Min(1)
        Long versionEsperada) {
}
