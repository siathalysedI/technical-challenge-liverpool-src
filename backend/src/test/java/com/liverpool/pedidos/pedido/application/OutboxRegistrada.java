package com.liverpool.pedidos.pedido.application;

import com.liverpool.pedidos.pedido.domain.evento.EventoDeDominio;

import java.util.ArrayList;
import java.util.List;

/** Outbox de prueba que guarda lo que recibiría el relay; el adaptador real llega con Mongo. */
class OutboxRegistrada implements PublicadorOutbox {

    private final List<EventoDeDominio> publicados = new ArrayList<>();

    @Override
    public void publicar(EventoDeDominio evento) {
        publicados.add(evento);
    }

    List<EventoDeDominio> publicados() {
        return List.copyOf(publicados);
    }

    int cantidadPublicados() {
        return publicados.size();
    }
}
