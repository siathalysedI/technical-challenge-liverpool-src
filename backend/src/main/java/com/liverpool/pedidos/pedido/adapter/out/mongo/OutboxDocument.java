package com.liverpool.pedidos.pedido.adapter.out.mongo;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Documento de pedidos_outbox, calcado del modelo de datos: payload ya en forma
 * de sobre AsyncAPI, procesadoAt nulo mientras es pendiente, e intentoPublicacion
 * para acotar los reintentos del relay. El índice parcial (procesadoAt null) no es
 * expresable con anotaciones de Spring Data y se crea en IndicesInicializador al
 * arrancar, con el mismo nombre y definición que el documento de diseño.
 */
@Document(collection = "pedidos_outbox")
@CompoundIndexes({
        @CompoundIndex(name = "idx_outbox_evento", def = "{'eventoId': 1}", unique = true)
})
public class OutboxDocument {

    @Id
    private String id;

    private String eventoId;
    private String tipoEvento;
    private String pedidoId;
    private long aggregateVersion;
    private Map<String, Object> payload = new LinkedHashMap<>();
    private Instant creadoEn;
    private Instant procesadoAt;
    private int intentoPublicacion;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getEventoId() {
        return eventoId;
    }

    public void setEventoId(String eventoId) {
        this.eventoId = eventoId;
    }

    public String getTipoEvento() {
        return tipoEvento;
    }

    public void setTipoEvento(String tipoEvento) {
        this.tipoEvento = tipoEvento;
    }

    public String getPedidoId() {
        return pedidoId;
    }

    public void setPedidoId(String pedidoId) {
        this.pedidoId = pedidoId;
    }

    public long getAggregateVersion() {
        return aggregateVersion;
    }

    public void setAggregateVersion(long aggregateVersion) {
        this.aggregateVersion = aggregateVersion;
    }

    public Map<String, Object> getPayload() {
        return payload;
    }

    public void setPayload(Map<String, Object> payload) {
        this.payload = payload;
    }

    public Instant getCreadoEn() {
        return creadoEn;
    }

    public void setCreadoEn(Instant creadoEn) {
        this.creadoEn = creadoEn;
    }

    public Instant getProcesadoAt() {
        return procesadoAt;
    }

    public void setProcesadoAt(Instant procesadoAt) {
        this.procesadoAt = procesadoAt;
    }

    public int getIntentoPublicacion() {
        return intentoPublicacion;
    }

    public void setIntentoPublicacion(int intentoPublicacion) {
        this.intentoPublicacion = intentoPublicacion;
    }
}
