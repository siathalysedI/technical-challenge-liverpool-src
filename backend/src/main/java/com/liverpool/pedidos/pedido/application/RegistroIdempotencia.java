package com.liverpool.pedidos.pedido.application;

import com.liverpool.pedidos.pedido.domain.Pedido;

import java.util.Optional;

/**
 * Puerto de idempotencia en la creación (ADR-003): la Idempotency-Key guarda la
 * huella del payload y el pedido resultante. Reenviar la misma clave con la misma
 * huella devuelve el pedido original; con huella distinta es una colisión.
 */
public interface RegistroIdempotencia {

    Optional<Entrada> buscar(String clave);

    void guardar(String clave, String huella, Pedido pedido);

    record Entrada(String huella, Pedido pedido) {
    }
}
