package com.liverpool.pedidos.pedido.adapter.in.rest;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.liverpool.pedidos.pedido.domain.Canal;
import com.liverpool.pedidos.pedido.domain.LineaPedido;
import com.liverpool.pedidos.pedido.domain.Money;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;

/**
 * Payload de alta según openapi.yaml (PedidoCreacion). La Bean Validation rechaza
 * forma y rangos en el borde; las reglas del dominio corren después en la fábrica
 * del agregado. El precio entra como BigDecimal exacto y aquí mismo se convierte a
 * centavos: más de dos decimales no pasa (Digits) y un negativo tampoco.
 */
public record PedidoCreacionRequest(

        @NotBlank
        String clienteId,

        @NotNull
        Canal canal,

        String tiendaId,

        @NotEmpty
        @Valid
        List<Linea> lineas) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Linea(

            @NotBlank
            String sku,

            @Min(1)
            int cantidad,

            @NotNull
            @DecimalMin("0.00")
            @Digits(integer = 12, fraction = 2)
            BigDecimal precio) {

        LineaPedido aDominio() {
            return new LineaPedido(sku, cantidad, Money.de(precio));
        }
    }

    public List<LineaPedido> aLineasDominio() {
        return lineas.stream().map(Linea::aDominio).toList();
    }
}
