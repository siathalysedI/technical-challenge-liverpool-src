package com.liverpool.pedidos.pedido.application;

import java.util.Map;

/**
 * Puerto de publicación al broker. La clave de orden es el pedidoId: Pub/Sub
 * sostiene el orden por pedido cuando el tópico y la suscripción tienen la
 * ordenación activas (se declaran en Terraform, bloque S9).
 */
public interface PublicadorEventos {

    /** Lanza si el broker no confirma: el relay solo marca lo que el broker recibió. */
    void publicar(String topico, String claveOrden, Map<String, Object> payload);
}
