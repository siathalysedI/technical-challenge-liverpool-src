package com.liverpool.pedidos.pedido.adapter.in.rest;

import com.liverpool.pedidos.pedido.domain.LineaPedido;
import com.liverpool.pedidos.pedido.domain.Pedido;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Vista del agregado para el contrato (schema Pedido). La tienda viaja por
 * referencia: solo el id que el pedido guarda, porque el nombre pertenece al
 * maestro de otro contexto y aquí no se inventa.
 */
public record PedidoResponse(
        String id,
        String clienteId,
        String canal,
        String estado,
        Tienda tienda,
        List<Linea> lineas,
        BigDecimal total,
        long version,
        Instant creadoEn,
        Instant actualizadoEn) {

    public record Tienda(String id, String nombre) {
    }

    public record Linea(String sku, int cantidad, BigDecimal precio) {
    }

    public static PedidoResponse from(Pedido pedido) {
        List<Linea> lineas = pedido.lineas().stream()
                .map(PedidoResponse::linea)
                .toList();
        Tienda tienda = pedido.tiendaId() == null
                ? null
                : new Tienda(pedido.tiendaId(), null);
        return new PedidoResponse(pedido.id(), pedido.clienteId(), pedido.canal().name(),
                pedido.estado().name(), tienda, lineas, pedido.total().importe(),
                pedido.version(), pedido.creadoEn(), pedido.actualizadoEn());
    }

    private static Linea linea(LineaPedido linea) {
        return new Linea(linea.sku(), linea.cantidad(), linea.precio().importe());
    }
}
