package com.liverpool.pedidos.pedido.application;

import com.liverpool.pedidos.pedido.domain.Pedido;

import java.util.List;

/**
 * Página materializada por el almacén: contenido, la página pedida y el total de
 * documentos que cumplen los criterios, con el que el borde REST calcula totalPages.
 */
public record ResultadoBusqueda(List<Pedido> contenido, Pagina pagina, long totalElementos) {

    public ResultadoBusqueda {
        contenido = List.copyOf(contenido);
    }

    public static ResultadoBusqueda vacia(Pagina pagina) {
        return new ResultadoBusqueda(List.of(), pagina, 0L);
    }
}
