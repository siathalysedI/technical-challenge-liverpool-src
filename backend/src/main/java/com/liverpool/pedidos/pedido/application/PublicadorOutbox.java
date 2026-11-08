package com.liverpool.pedidos.pedido.application;

import com.liverpool.pedidos.pedido.domain.evento.EventoDeDominio;

/**
 * Puerto de salida de eventos. La implementación escribe el evento en la colección
 * de outbox dentro de la misma transacción que el cambio del pedido (ADR-003):
 * ningún evento de un cambio que no se guardó, ningún cambio guardado sin su evento.
 */
public interface PublicadorOutbox {

    void publicar(EventoDeDominio evento);
}
