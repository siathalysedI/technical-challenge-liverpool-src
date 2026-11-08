package com.liverpool.pedidos.pedido.application;

/**
 * La versión que el llamador leyó ya no es la vigente: otro cambio ganó primero.
 * El adaptador REST la convierte en 409 según openapi.yaml.
 */
public class ConflictoVersionException extends RuntimeException {

    public ConflictoVersionException(String pedidoId, long versionEsperada, long versionActual) {
        super("conflicto de versión en " + pedidoId + ": esperada " + versionEsperada
                + ", actual " + versionActual);
    }
}
