package com.liverpool.pedidos.pedido.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Money en centavos: exacto por construcción, sin double. El caso base es el del
 * contrato: 1299.00 x 1 + 499.50 x 2 = 2298.00, que en flotantes sería 2298.0000000000002.
 */
class MoneyTest {

    @Test
    void convierteImportesConDecimalesACentavosExactos() {
        assertThat(Money.de(new BigDecimal("1299.00")).centavos()).isEqualTo(129900L);
        assertThat(Money.de(new BigDecimal("499.50")).centavos()).isEqualTo(49950L);
        assertThat(Money.de(new BigDecimal("1299")).centavos()).isEqualTo(129900L);
        assertThat(Money.de(new BigDecimal("0.00")).centavos()).isZero();
    }

    @Test
    void rechazaMasDeDosDecimalesEnLugarDeRedondear() {
        assertThatThrownBy(() -> Money.de(new BigDecimal("499.505")))
                .isInstanceOf(ArithmeticException.class);
    }

    @Test
    void rechazaImportesNegativos() {
        assertThatThrownBy(() -> Money.de(new BigDecimal("-1.00")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.deCentavos(-5L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sumaYMultiplicacionSonExactas() {
        Money uno = Money.de(new BigDecimal("1299.00"));
        Money dos = Money.de(new BigDecimal("499.50")).porCantidad(2);
        assertThat(uno.sumar(dos).importe()).isEqualByComparingTo(new BigDecimal("2298.00"));
        assertThat(uno.sumar(dos).centavos()).isEqualTo(229800L);
    }

    @Test
    void importeDevuelveDosDecimales() {
        assertThat(Money.deCentavos(229800L).importe().toPlainString()).isEqualTo("2298.00");
        assertThat(Money.deCentavos(49950L).toString()).isEqualTo("499.50");
    }

    @Test
    void igualadPorCentavos() {
        assertThat(Money.de(new BigDecimal("499.5"))).isEqualTo(Money.deCentavos(49950L));
        assertThat(Money.de(new BigDecimal("499.5")).hashCode())
                .isEqualTo(Money.deCentavos(49950L).hashCode());
        assertThat(Money.deCentavos(100L)).isNotEqualTo(Money.deCentavos(101L));
    }

    @Test
    void rechazaCantidadCeroOMenorEnMultiplicacion() {
        assertThatThrownBy(() -> Money.deCentavos(100L).porCantidad(0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
