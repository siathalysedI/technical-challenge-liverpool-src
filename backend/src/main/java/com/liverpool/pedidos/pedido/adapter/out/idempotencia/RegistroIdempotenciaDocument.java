package com.liverpool.pedidos.pedido.adapter.out.idempotencia;

import com.liverpool.pedidos.pedido.adapter.out.mongo.PedidoDocument;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * La clave de idempotencia guarda la huella del payload y el pedido resultante.
 * La vida de la clave es de un día —tiempo holgado para reintentos de red y
 * suficiente para que la colección no crezca sin fin en el M0 (fila 34 del
 * maestro: la vida de las claves es configurable)—.
 */
@Document(collection = "pedidos_idempotencia")
public class RegistroIdempotenciaDocument {

    @Id
    private String clave;

    private String huella;
    private PedidoDocument pedido;

    @Indexed(expireAfterSeconds = 86_400)
    private Instant creadoEn;

    public String getClave() {
        return clave;
    }

    public void setClave(String clave) {
        this.clave = clave;
    }

    public String getHuella() {
        return huella;
    }

    public void setHuella(String huella) {
        this.huella = huella;
    }

    public PedidoDocument getPedido() {
        return pedido;
    }

    public void setPedido(PedidoDocument pedido) {
        this.pedido = pedido;
    }

    public Instant getCreadoEn() {
        return creadoEn;
    }

    public void setCreadoEn(Instant creadoEn) {
        this.creadoEn = creadoEn;
    }
}
