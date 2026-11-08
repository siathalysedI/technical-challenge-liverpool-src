package com.liverpool.pedidos.pedido.adapter.out.mongo;

import com.liverpool.pedidos.pedido.application.RegistroEventosProcesados;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

/**
 * La tabla de procesados sobre Mongo. insert y fuera: si el eventoId ya está,
 * el duplicado llega del broker y la llave lo dice sin lectura previa.
 */
@Repository
public class RegistroEventosProcesadosMongo implements RegistroEventosProcesados {

    private final MongoTemplate mongo;

    public RegistroEventosProcesadosMongo(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public boolean visto(String eventoId) {
        return mongo.exists(new Query(Criteria.where("_id").is(eventoId)), EventoProcesadoDocument.class);
    }

    @Override
    public Optional<Long> ultimaVersionProcesada(String pedidoId) {
        return Optional.ofNullable(mongo.findOne(new Query(Criteria.where("pedidoId").is(pedidoId))
                        .with(Sort.by(Sort.Direction.DESC, "version"))
                        .limit(1),
                EventoProcesadoDocument.class)).map(EventoProcesadoDocument::getVersion);
    }

    @Override
    public void marcar(String eventoId, String pedidoId, long version, Instant cuando) {
        EventoProcesadoDocument documento = new EventoProcesadoDocument();
        documento.setEventoId(eventoId);
        documento.setPedidoId(pedidoId);
        documento.setVersion(version);
        documento.setProcesadoEn(cuando);
        try {
            mongo.insert(documento);
        } catch (DuplicateKeyException e) {
            // Correr contra el duplicado del broker es un acierto, no un error.
        }
    }
}
