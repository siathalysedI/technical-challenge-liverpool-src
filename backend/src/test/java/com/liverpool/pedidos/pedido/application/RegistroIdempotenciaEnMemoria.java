package com.liverpool.pedidos.pedido.application;

import com.liverpool.pedidos.pedido.domain.Pedido;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Registro de idempotencia de prueba: clave → huella y pedido de su primera respuesta. */
class RegistroIdempotenciaEnMemoria implements RegistroIdempotencia {

    private final Map<String, Entrada> entradas = new HashMap<>();

    @Override
    public Optional<Entrada> buscar(String clave) {
        return Optional.ofNullable(entradas.get(clave));
    }

    @Override
    public void guardar(String clave, String huella, Pedido pedido) {
        entradas.put(clave, new Entrada(huella, pedido));
    }

    int cantidadClaves() {
        return entradas.size();
    }
}
