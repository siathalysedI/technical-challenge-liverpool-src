package com.liverpool.pedidos.pedido.adapter.out.mongo;

import com.mongodb.client.model.IndexOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import org.bson.Document;

/**
 * El índice parcial de la bandeja —solo los pendientes, procesadoAt null, como lo
 * define docs/architecture/08--MODELO-MONGO.md— no es expresable con las
 * anotaciones de Spring Data; se crea explícito al arrancar, con el mismo nombre
 * y definición del documento de diseño. Los demás índices salen de las
 * anotaciones porque auto-index-creation está activo.
 */
@Component
@Profile("!local")
public class IndicesInicializador {

    private static final Logger log = LoggerFactory.getLogger(IndicesInicializador.class);

    private final MongoTemplate mongo;

    public IndicesInicializador(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void crearIndicePendiente() {
        try {
            mongo.getCollection("pedidos_outbox").createIndex(
                    new Document("procesadoAt", 1).append("creadoEn", 1),
                    new IndexOptions()
                            .name("idx_outbox_pendiente")
                            .partialFilterExpression(new Document("procesadoAt", null)));
        } catch (RuntimeException e) {
            // El arranque no puede depender del almacén (local sin Mongo levanta
            // perezoso): sin índice el relay funciona igual, solo escanea la cola.
            log.warn("no se pudo crear idx_outbox_pendiente: {}", e.getMessage());
        }
    }
}
