package com.liverpool.pedidos.pedido.domain;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;

/**
 * Importe monetario del pedido. El dominio guarda centavos enteros: la aritmética
 * es exacta y no se toca double en ningún cálculo. La entrada desde BigDecimal
 * rechaza fracciones de centavo en lugar de redondearlas, para que un precio con
 * más decimales de los permitidos falle en el borde y no se cuele como centavo
 * imaginario.
 */
public final class Money {

    private static final BigInteger FACTOR_CENTAVOS = BigInteger.valueOf(100);

    public static final Money CERO = new Money(0L);

    private final long centavos;

    private Money(long centavos) {
        if (centavos < 0) {
            throw new IllegalArgumentException("un importe no puede ser negativo: " + centavos);
        }
        this.centavos = centavos;
    }

    public static Money deCentavos(long centavos) {
        return new Money(centavos);
    }

    /**
     * Convierte un importe con decimales (el formato del contrato REST) a centavos.
     * Lanza ArithmeticException si el importe tiene más de dos decimales.
     */
    public static Money de(BigDecimal importe) {
        Objects.requireNonNull(importe, "el importe no puede ser nulo");
        BigInteger centavos = importe.movePointRight(2).toBigIntegerExact();
        return new Money(centavos.longValueExact());
    }

    public Money sumar(Money otro) {
        Objects.requireNonNull(otro, "no se puede sumar un importe nulo");
        return new Money(Math.addExact(centavos, otro.centavos));
    }

    /** Precio de la línea: importe unitario por cantidad, sin redondeo. */
    public Money porCantidad(int cantidad) {
        if (cantidad < 1) {
            throw new IllegalArgumentException("la cantidad debe ser al menos 1: " + cantidad);
        }
        return new Money(Math.multiplyExact(centavos, (long) cantidad));
    }

    public long centavos() {
        return centavos;
    }

    /** Valor con decimales, para serializar en el contrato. */
    public BigDecimal importe() {
        return BigDecimal.valueOf(centavos, 2);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Money)) {
            return false;
        }
        return centavos == ((Money) o).centavos;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(centavos);
    }

    @Override
    public String toString() {
        return importe().toPlainString();
    }
}
