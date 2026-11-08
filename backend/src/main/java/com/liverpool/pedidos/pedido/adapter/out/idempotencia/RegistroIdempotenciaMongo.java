package com.liverpool.pedidos.pedido.adapter.out.idempotencia;

import com.liverpool.pedidos.pedido.adapter.out.mongo.PedidoDocument;
import com.liverpool.pedidos.pedido.application.ConflictoIdempotenciaException;
import com.liverpool.pedidos.pedido.application.RegistroIdempotencia;
import com.liverpool.pedidos.pedido.domain.Pedido;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

/**
 * Guardado de la idempotencia en Mongo. El alta es insert a propósito: si dos
 * peticiones concurrentes compiten por la misma clave, la que llega segunda
 * choca por llave duplicada y el servicio lo resuelve como colisión, sin crear
 * un pedido doble por debajo.
 */
@Repository
public class RegistroIdempotenciaMongo implements RegistroIdempotencia {

    private final MongoTemplate mongo;

    public RegistroIdempotenciaMongo(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public Optional<Entrada> buscar(String clave) {
        return Optional.ofNullable(mongo.findById(clave, RegistroIdempotenciaDocument.class))
                .map(documento -> new Entrada(documento.getHuella(), documento.getPedido().aDominio()));
    }

    @Override
    public void guardar(String clave, String huella, Pedido pedido) {
        RegistroIdempotenciaDocument documento = new RegistroIdempotenciaDocument();
        documento.setClave(clave);
        documento.setHuella(huella);
        documento.setPedido(PedidoDocument.desde(pedido));
        documento.setCreadoEn(Instant.now());
        try {
            mongo.insert(documento);
        } catch (DuplicateKeyException e) {
            throw new ConflictoIdempotenciaException(clave);
        }
    }
}
