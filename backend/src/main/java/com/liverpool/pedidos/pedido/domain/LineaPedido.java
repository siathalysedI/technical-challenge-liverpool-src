package com.liverpool.pedidos.pedido.domain;

import java.util.Objects;

/**
 * Línea del pedido: referencia de catálogo (sku), cantidad y el precio unitario
 * congelado al crear. El precio vive en la línea porque el pedido conserva el
 * precio de su momento aunque el catálogo cambie (ver docs/architecture/08--MODELO-MONGO.md).
 */
public final class LineaPedido {

    private final String sku;
    private final int cantidad;
    private final Money precio;

    public LineaPedido(String sku, int cantidad, Money precio) {
        if (sku == null || sku.isBlank()) {
            throw new IllegalArgumentException("la línea necesita un sku");
        }
        if (cantidad < 1) {
            throw new IllegalArgumentException("la cantidad debe ser al menos 1: " + cantidad);
        }
        this.sku = sku;
        this.cantidad = cantidad;
        this.precio = Objects.requireNonNull(precio, "la línea necesita precio");
    }

    public Money subtotal() {
        return precio.porCantidad(cantidad);
    }

    public String sku() {
        return sku;
    }

    public int cantidad() {
        return cantidad;
    }

    public Money precio() {
        return precio;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof LineaPedido)) {
            return false;
        }
        LineaPedido otra = (LineaPedido) o;
        return cantidad == otra.cantidad
                && sku.equals(otra.sku)
                && precio.equals(otra.precio);
    }

    @Override
    public int hashCode() {
        return Objects.hash(sku, cantidad, precio);
    }

    @Override
    public String toString() {
        return sku + "x" + cantidad + "@" + precio;
    }
}
