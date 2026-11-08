package com.liverpool.pedidos.pedido.adapter.out.mongo;

import com.liverpool.pedidos.pedido.application.BandejaOutbox;
import com.liverpool.pedidos.pedido.application.PublicadorOutbox;
import com.liverpool.pedidos.pedido.application.RegistroOutbox;
import com.liverpool.pedidos.pedido.domain.LineaPedido;
import com.liverpool.pedidos.pedido.domain.evento.EstadoCambiado;
import com.liverpool.pedidos.pedido.domain.evento.EventoDeDominio;
import com.liverpool.pedidos.pedido.domain.evento.PedidoCreado;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Bandeja de salida sobre Mongo (fila 35 del maestro: pedido y evento se escriben
 * juntos). En M0 no hay transacciones de varios documentos sin replica set, y la
 * decisión es el orden de escrituras: primero el pedido (condicionado por versión),
 * después el evento aquí. Así nunca se publica un evento de un cambio que no se
 * guardó; si el proceso cae entre las dos escrituras se pierde el evento —una
 * ventana de milisegundos que se cierra con transacción al pasar a replica set,
 * y esa verificación entra en las de integración (S7).
 */
@Repository
public class OutboxRepository implements PublicadorOutbox, BandejaOutbox {

    private static final int LIMITE_REINTENTOS = 5;

    private final MongoTemplate mongo;

    public OutboxRepository(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public void publicar(EventoDeDominio evento) {
        OutboxDocument documento = new OutboxDocument();
        documento.setId("ob-" + UUID.randomUUID());
        documento.setEventoId(evento.eventoId());
        documento.setTipoEvento(evento.tipoEvento());
        documento.setPedidoId(evento.pedidoId());
        documento.setAggregateVersion(evento.version());
        documento.setPayload(sobre(evento));
        documento.setCreadoEn(Instant.now());
        documento.setIntentoPublicacion(0);
        mongo.insert(documento);
    }

    @Override
    public List<RegistroOutbox> pendientes(int limite) {
        Query consulta = new Query(Criteria.where("procesadoAt").is(null)
                .and("intentoPublicacion").lt(LIMITE_REINTENTOS))
                .with(Sort.by(Sort.Direction.ASC, "creadoEn"))
                .limit(limite);
        return mongo.find(consulta, OutboxDocument.class).stream()
                .map(documento -> new RegistroOutbox(documento.getId(), documento.getEventoId(),
                        documento.getTipoEvento(), documento.getPedidoId(),
                        documento.getAggregateVersion(), documento.getPayload(),
                        documento.getIntentoPublicacion()))
                .toList();
    }

    @Override
    public void marcado(String id, Instant cuando) {
        mongo.updateFirst(new Query(Criteria.where("_id").is(id)),
                new Update().set("procesadoAt", cuando), OutboxDocument.class);
    }

    @Override
    public void reintentoFallido(String id) {
        mongo.updateFirst(new Query(Criteria.where("_id").is(id)),
                new Update().inc("intentoPublicacion", 1), OutboxDocument.class);
    }

    @Override
    public void podarPublicadosAntesDe(Instant corte) {
        mongo.remove(new Query(Criteria.where("procesadoAt").ne(null)
                .and("creadoEn").lt(corte)), OutboxDocument.class);
    }

    /**
     * Sobre del contrato asyncapi.yaml: eventoId, tipoEvento, pedidoId, version,
     * ocurrioEn y data con la carga propia de cada tipo. Se arma aquí y el relay
     * lo publica tal cual, sin reinterpretarlo después. Visible de paquete para
     * poder probar la forma sin arrancar Mongo.
     */
    static Map<String, Object> sobre(EventoDeDominio evento) {
        Map<String, Object> sobre = new LinkedHashMap<>();
        sobre.put("eventoId", evento.eventoId());
        sobre.put("tipoEvento", evento.tipoEvento());
        sobre.put("pedidoId", evento.pedidoId());
        sobre.put("version", evento.version());
        sobre.put("ocurrioEn", evento.ocurrioEn().toString());
        sobre.put("data", datos(evento));
        return sobre;
    }

    private static Map<String, Object> datos(EventoDeDominio evento) {
        Map<String, Object> datos = new LinkedHashMap<>();
        if (evento instanceof PedidoCreado creado) {
            datos.put("clienteId", creado.clienteId());
            datos.put("canal", creado.canal().name());
            datos.put("estado", creado.estado().name());
            if (creado.tiendaId() != null) {
                datos.put("tiendaId", creado.tiendaId());
            }
            List<Map<String, Object>> lineas = new ArrayList<>();
            for (LineaPedido linea : creado.lineas()) {
                Map<String, Object> entrada = new LinkedHashMap<>();
                entrada.put("sku", linea.sku());
                entrada.put("cantidad", linea.cantidad());
                entrada.put("precio", linea.precio().importe());
                lineas.add(entrada);
            }
            datos.put("lineas", lineas);
        } else if (evento instanceof EstadoCambiado cambio) {
            datos.put("estadoAnterior", cambio.estadoAnterior().name());
            datos.put("estadoNuevo", cambio.estadoNuevo().name());
        } else {
            throw new IllegalArgumentException("evento sin forma en el contrato: " + evento.tipoEvento());
        }
        return datos;
    }
}
