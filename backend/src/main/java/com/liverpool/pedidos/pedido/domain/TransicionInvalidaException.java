package com.liverpool.pedidos.pedido.domain;

/**
 * La transición pedida no está en la máquina autorizada. El adaptador REST la
 * convierte en 422 según openapi.yaml.
 */
public class TransicionInvalidaException extends RuntimeException {

    public TransicionInvalidaException(EstadoPedido desde, EstadoPedido hacia) {
        super("no se puede pasar de " + desde + " a " + hacia);
    }
}
