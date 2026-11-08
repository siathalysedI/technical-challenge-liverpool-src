package com.liverpool.pedidos.pedido.adapter.out.mongo;

import com.liverpool.pedidos.pedido.domain.Canal;
import com.liverpool.pedidos.pedido.domain.EstadoPedido;
import com.liverpool.pedidos.pedido.domain.LineaPedido;
import com.liverpool.pedidos.pedido.domain.Money;
import com.liverpool.pedidos.pedido.domain.Pedido;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Documento de la colección pedidos (docs/architecture/08--MODELO-MONGO.md): líneas
 * embebidas porque se leen y se escriben con el pedido, tienda y catálogo por
 * referencia. Los importes viajan como Decimal128 de dos decimales —Mongo los
 * guarda exactos— y se convierten a centavos en Money al pasar al dominio.
 *
 * version es el token de concurrencia optimista; la anotación documenta la
 * intención y respalda cualquier save() futuro, pero la escritura buena es la
 * condicionada de PedidoMongoRepository, que filtra por la versión leída.
 */
@Document(collection = "pedidos")
@CompoundIndexes({
        @CompoundIndex(name = "idx_cliente_fecha", def = "{'clienteId': 1, 'creadoEn': -1}"),
        @CompoundIndex(name = "idx_estado_fecha", def = "{'estado': 1, 'creadoEn': -1}"),
        @CompoundIndex(name = "idx_tienda_estado", def = "{'tiendaId': 1, 'estado': 1}"),
        @CompoundIndex(name = "idx_lineas_sku", def = "{'lineas.sku': 1}")
})
public class PedidoDocument {

    @Id
    private String id;

    private String clienteId;
    private Canal canal;
    private EstadoPedido estado;
    private String tiendaId;
    private List<LineaDocumento> lineas = new ArrayList<>();
    private BigDecimal total;

    @Version
    private long version;

    private Instant creadoEn;
    private Instant actualizadoEn;

    /** Línea embebida: sku de referencia, cantidad y precio congelado al crear. */
    public static class LineaDocumento {

        private String sku;
        private int cantidad;
        private BigDecimal precio;

        public LineaDocumento() {
        }

        LineaDocumento(String sku, int cantidad, BigDecimal precio) {
            this.sku = sku;
            this.cantidad = cantidad;
            this.precio = precio;
        }

        public String getSku() {
            return sku;
        }

        public void setSku(String sku) {
            this.sku = sku;
        }

        public int getCantidad() {
            return cantidad;
        }

        public void setCantidad(int cantidad) {
            this.cantidad = cantidad;
        }

        public BigDecimal getPrecio() {
            return precio;
        }

        public void setPrecio(BigDecimal precio) {
            this.precio = precio;
        }
    }

    public static PedidoDocument desde(Pedido pedido) {
        PedidoDocument documento = new PedidoDocument();
        documento.setId(pedido.id());
        documento.setClienteId(pedido.clienteId());
        documento.setCanal(pedido.canal());
        documento.setEstado(pedido.estado());
        documento.setTiendaId(pedido.tiendaId());
        documento.setLineas(pedido.lineas().stream()
                .map(linea -> new LineaDocumento(linea.sku(), linea.cantidad(), linea.precio().importe()))
                .toList());
        documento.setTotal(pedido.total().importe());
        documento.setVersion(pedido.version());
        documento.setCreadoEn(pedido.creadoEn());
        documento.setActualizadoEn(pedido.actualizadoEn());
        return documento;
    }

    public Pedido aDominio() {
        List<LineaPedido> lineas = this.lineas.stream()
                .map(linea -> new LineaPedido(linea.getSku(), linea.getCantidad(), Money.de(linea.getPrecio())))
                .toList();
        return Pedido.reconstituir(id, clienteId, canal, tiendaId, estado, lineas,
                version, creadoEn, actualizadoEn);
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getClienteId() {
        return clienteId;
    }

    public void setClienteId(String clienteId) {
        this.clienteId = clienteId;
    }

    public Canal getCanal() {
        return canal;
    }

    public void setCanal(Canal canal) {
        this.canal = canal;
    }

    public EstadoPedido getEstado() {
        return estado;
    }

    public void setEstado(EstadoPedido estado) {
        this.estado = estado;
    }

    public String getTiendaId() {
        return tiendaId;
    }

    public void setTiendaId(String tiendaId) {
        this.tiendaId = tiendaId;
    }

    public List<LineaDocumento> getLineas() {
        return lineas;
    }

    public void setLineas(List<LineaDocumento> lineas) {
        this.lineas = lineas;
    }

    public BigDecimal getTotal() {
        return total;
    }

    public void setTotal(BigDecimal total) {
        this.total = total;
    }

    public long getVersion() {
        return version;
    }

    public void setVersion(long version) {
        this.version = version;
    }

    public Instant getCreadoEn() {
        return creadoEn;
    }

    public void setCreadoEn(Instant creadoEn) {
        this.creadoEn = creadoEn;
    }

    public Instant getActualizadoEn() {
        return actualizadoEn;
    }

    public void setActualizadoEn(Instant actualizadoEn) {
        this.actualizadoEn = actualizadoEn;
    }
}
