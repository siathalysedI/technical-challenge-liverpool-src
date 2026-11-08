package com.liverpool.pedidos.pedido.adapter.in.rest;

import com.liverpool.pedidos.pedido.application.ResultadoBusqueda;

import java.util.List;

/**
 * Sobre de paginación del contrato (PaginaPedidos): el total de páginas se calcula
 * aquí, a partir del total de elementos y el tamaño aplicado.
 */
public record PaginaPedidosResponse(
        List<PedidoResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages) {

    public static PaginaPedidosResponse from(ResultadoBusqueda resultado) {
        List<PedidoResponse> contenido = resultado.contenido().stream()
                .map(PedidoResponse::from)
                .toList();
        int totalPages = (int) Math.ceil((double) resultado.totalElementos() / resultado.pagina().tamano());
        return new PaginaPedidosResponse(contenido, resultado.pagina().indice(),
                resultado.pagina().tamano(), resultado.totalElementos(), totalPages);
    }
}
