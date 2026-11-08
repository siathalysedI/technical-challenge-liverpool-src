package com.liverpool.pedidos.pedido.application;

import com.liverpool.pedidos.pedido.domain.Pedido;

import java.util.Optional;

/**
 * Puerto de persistencia del agregado. La escritura es condicionada a la versión
 * esperada (concurrencia optimista, ADR-003): en Mongo se resuelve con un updateOne
 * filtrando por version. Para el alta, versionEsperada es 0 porque el documento
 * todavía no existe.
 */
public interface PedidoRepository {

    Optional<Pedido> buscar(String id);

    /**
     * Guarda el pedido solo si la versión vigente coincide con versionEsperada.
     * Lanza ConflictoVersionException si otra operación avanzó la versión primero.
     */
    void guardarCondicionado(Pedido pedido, long versionEsperada);
}
