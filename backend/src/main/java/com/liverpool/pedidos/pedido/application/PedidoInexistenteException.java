package com.liverpool.pedidos.pedido.application;

/** No existe un pedido con ese identificador: 404 en REST. */
public class PedidoInexistenteException extends RuntimeException {

    public PedidoInexistenteException(String pedidoId) {
        super("no existe el pedido " + pedidoId);
    }
}
