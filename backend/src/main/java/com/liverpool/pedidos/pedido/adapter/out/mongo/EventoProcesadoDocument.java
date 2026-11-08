package com.liverpool.pedidos.pedido.adapter.out.mongo;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Tabla de eventos ya procesados por este consumidor: el _id es el eventoId, así
 * la deduplicación es la llave misma. La versión por pedido se consulta con el
 * índice compuesto. TTL a 30 días: muy por encima de cualquier ventana de
 * reenvío de Pub/Sub y suficiente para que el M0 no acumule historia infinita.
 */
@Document(collection = "pedidos_eventos_procesados")
@CompoundIndex(name = "idx_consumo_pedido_version", def = "{'pedidoId': 1, 'version': -1}")
public class EventoProcesadoDocument {

    @Id
    private String eventoId;

    private String pedidoId;
    private long version;

    @Indexed(expireAfterSeconds = 2_592_000)
    private Instant procesadoEn;

    public String getEventoId() {
        return eventoId;
    }

    public void setEventoId(String eventoId) {
        this.eventoId = eventoId;
    }

    public String getPedidoId() {
        return pedidoId;
    }

    public void setPedidoId(String pedidoId) {
        this.pedidoId = pedidoId;
    }

    public long getVersion() {
        return version;
    }

    public void setVersion(long version) {
        this.version = version;
    }

    public Instant getProcesadoEn() {
        return procesadoEn;
    }

    public void setProcesadoEn(Instant procesadoEn) {
        this.procesadoEn = procesadoEn;
    }
}
