package com.liverpool.pedidos.pedido.application;

/** La clave de idempotencia se reutilizó con un payload distinto: 409 en REST. */
public class ConflictoIdempotenciaException extends RuntimeException {

    public ConflictoIdempotenciaException(String clave) {
        super("la Idempotency-Key " + clave + " ya se usó con un pedido distinto");
    }
}
