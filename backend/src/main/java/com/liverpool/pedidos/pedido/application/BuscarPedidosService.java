package com.liverpool.pedidos.pedido.application;

import java.util.Objects;

/**
 * Caso de uso de búsqueda paginada (GET /pedidos). La página la resuelve el
 * almacén contra sus índices; aquí solo se garantizan los criterios.
 */
public class BuscarPedidosService {

    private final PedidoRepository pedidos;

    public BuscarPedidosService(PedidoRepository pedidos) {
        this.pedidos = Objects.requireNonNull(pedidos);
    }

    public ResultadoBusqueda buscar(CriteriosBusqueda criterios, Pagina pagina) {
        return pedidos.buscar(criterios, pagina);
    }
}
