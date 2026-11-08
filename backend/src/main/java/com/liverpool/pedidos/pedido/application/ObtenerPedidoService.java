package com.liverpool.pedidos.pedido.application;

import com.liverpool.pedidos.pedido.domain.Pedido;

import java.util.Objects;

/**
 * Caso de uso de detalle: un pedido por su identificador. Sin lógica de negocio;
 * existe para que el controlador no hable con el reposatorio a pelo.
 */
public class ObtenerPedidoService {

    private final PedidoRepository pedidos;

    public ObtenerPedidoService(PedidoRepository pedidos) {
        this.pedidos = Objects.requireNonNull(pedidos);
    }

    public Pedido obtener(String pedidoId) {
        return pedidos.buscar(pedidoId).orElseThrow(() -> new PedidoInexistenteException(pedidoId));
    }
}
