package com.liverpool.pedidos.pedido.domain;

import com.liverpool.pedidos.pedido.domain.evento.EventoDeDominio;
import com.liverpool.pedidos.pedido.domain.evento.EstadoCambiado;
import com.liverpool.pedidos.pedido.domain.evento.PedidoCreado;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Agregado pedido. La fábrica crear() valida los invariantes y deja el pedido en
 * CREADO con versión 1; cada transición autorizada avanza el estado, incrementa la
 * versión y registra su evento de dominio en el mismo objeto. El total se calcula
 * sobre las líneas en centavos exactos y no se vuelve a tocar: el pedido conserva
 * los precios de su momento.
 */
public final class Pedido {

    private final String id;
    private final String clienteId;
    private final Canal canal;
    private final String tiendaId;
    private final List<LineaPedido> lineas;
    private final Money total;
    private final Instant creadoEn;

    private EstadoPedido estado;
    private long version;
    private Instant actualizadoEn;
    private final List<EventoDeDominio> eventosPendientes = new ArrayList<>();

    private Pedido(String id, String clienteId, Canal canal, String tiendaId,
                   List<LineaPedido> lineas, Instant creadoEn) {
        this.id = Objects.requireNonNull(id, "el pedido necesita identificador");
        if (clienteId == null || clienteId.isBlank()) {
            throw new IllegalArgumentException("el pedido necesita un clienteId");
        }
        this.clienteId = clienteId;
        this.canal = Objects.requireNonNull(canal, "el pedido necesita canal");
        this.tiendaId = tiendaId;
        this.lineas = Collections.unmodifiableList(new ArrayList<>(lineas));
        this.total = lineas.stream()
                .map(LineaPedido::subtotal)
                .reduce(Money.CERO, Money::sumar);
        this.creadoEn = Objects.requireNonNull(creadoEn, "el pedido necesita creadoEn");
        this.actualizadoEn = creadoEn;
    }

    /**
     * Alta del pedido: nace en CREADO, con versión 1 y su PedidoCreado listo para
     * el outbox. Un pedido sin líneas no es un pedido.
     */
    public static Pedido crear(String id, String clienteId, Canal canal, String tiendaId,
                               List<LineaPedido> lineas, Instant creadoEn) {
        if (lineas == null || lineas.isEmpty()) {
            throw new IllegalArgumentException("el pedido necesita al menos una línea");
        }
        Pedido pedido = new Pedido(id, clienteId, canal, tiendaId, lineas, creadoEn);
        pedido.estado = EstadoPedido.CREADO;
        pedido.version = 1L;
        pedido.eventosPendientes.add(new PedidoCreado(
                pedido.id, pedido.version, creadoEn,
                pedido.clienteId, pedido.canal, pedido.estado, pedido.tiendaId, pedido.lineas));
        return pedido;
    }

    /**
     * Reconstrucción desde el almacén: el agregado vuelve tal como quedó guardado,
     * con sus eventos ya entregados al outbox (por eso no se registran pendientes).
     */
    public static Pedido reconstituir(String id, String clienteId, Canal canal, String tiendaId,
                                      EstadoPedido estado, List<LineaPedido> lineas, long version,
                                      Instant creadoEn, Instant actualizadoEn) {
        if (lineas == null || lineas.isEmpty()) {
            throw new IllegalArgumentException("el pedido necesita al menos una línea");
        }
        if (version < 1) {
            throw new IllegalArgumentException("la versión reconstruida debe ser al menos 1: " + version);
        }
        Pedido pedido = new Pedido(id, clienteId, canal, tiendaId, lineas, creadoEn);
        pedido.estado = Objects.requireNonNull(estado, "el pedido reconstruido necesita estado");
        pedido.version = version;
        pedido.actualizadoEn = Objects.requireNonNull(actualizadoEn, "el pedido necesita actualizadoEn");
        return pedido;
    }

    public void pagar(Instant cuando) {
        irA(EstadoPedido.PAGADO, cuando);
    }

    public void preparar(Instant cuando) {
        irA(EstadoPedido.EN_PREPARACION, cuando);
    }

    public void listoParaRecoger(Instant cuando) {
        irA(EstadoPedido.LISTO_PARA_RECOGER, cuando);
    }

    public void entregar(Instant cuando) {
        irA(EstadoPedido.ENTREGADO, cuando);
    }

    public void cancelar(Instant cuando) {
        irA(EstadoPedido.CANCELADO, cuando);
    }

    private void irA(EstadoPedido destino, Instant cuando) {
        Objects.requireNonNull(cuando, "la transición necesita un instante");
        if (!estado.puedeIrA(destino)) {
            throw new TransicionInvalidaException(estado, destino);
        }
        EstadoPedido anterior = estado;
        estado = destino;
        version++;
        actualizadoEn = cuando;
        eventosPendientes.add(new EstadoCambiado(id, version, cuando, anterior, destino));
    }

    /** Eventos registrados desde el último vaciado; el servicio los entrega al outbox. */
    public List<EventoDeDominio> eventosPendientes() {
        return Collections.unmodifiableList(new ArrayList<>(eventosPendientes));
    }

    public void vaciarEventosPendientes() {
        eventosPendientes.clear();
    }

    public String id() {
        return id;
    }

    public String clienteId() {
        return clienteId;
    }

    public Canal canal() {
        return canal;
    }

    public String tiendaId() {
        return tiendaId;
    }

    public List<LineaPedido> lineas() {
        return lineas;
    }

    public Money total() {
        return total;
    }

    public EstadoPedido estado() {
        return estado;
    }

    public long version() {
        return version;
    }

    public Instant creadoEn() {
        return creadoEn;
    }

    public Instant actualizadoEn() {
        return actualizadoEn;
    }

    @Override
    public String toString() {
        return "Pedido{" + id + ", " + estado + ", v" + version + ", total " + total + "}";
    }
}
