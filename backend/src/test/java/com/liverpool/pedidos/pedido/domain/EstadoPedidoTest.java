package com.liverpool.pedidos.pedido.domain;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * La matriz completa origen→destino contra la máquina autorizada por el contrato.
 * Las aristas permitidas están escritas a mano (son la lista de openapi.yaml), no
 * leídas de la implementación: si el mapa del enum cambia de forma inesperada, esta
 * prueba lo detecta.
 */
class EstadoPedidoTest {

    private static final Set<String> ARISTAS_PERMITIDAS = Set.of(
            "CREADO->PAGADO",
            "CREADO->CANCELADO",
            "PAGADO->EN_PREPARACION",
            "PAGADO->CANCELADO",
            "EN_PREPARACION->LISTO_PARA_RECOGER",
            "LISTO_PARA_RECOGER->ENTREGADO"
    );

    static Stream<Arguments> todasLasCombinaciones() {
        return Arrays.stream(EstadoPedido.values())
                .flatMap(desde -> Arrays.stream(EstadoPedido.values())
                        .map(hacia -> Arguments.of(desde, hacia)));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("todasLasCombinaciones")
    void laMaquinaSoloAutorizaLasAristasDelContrato(EstadoPedido desde, EstadoPedido hacia) {
        boolean esperada = ARISTAS_PERMITIDAS.contains(desde.name() + "->" + hacia.name());
        assertThat(desde.puedeIrA(hacia))
                .as("transicion %s -> %s", desde, hacia)
                .isEqualTo(esperada);
    }

    @ParameterizedTest
    @MethodSource("combinacionesPermitidas")
    void lasAristasDelContratoExistenEnElEnum(EstadoPedido desde, EstadoPedido hacia) {
        assertThat(desde.puedeIrA(hacia)).isTrue();
    }

    static Stream<Arguments> combinacionesPermitidas() {
        List<String[]> pares = ARISTAS_PERMITIDAS.stream().map(a -> a.split("->")).toList();
        return pares.stream()
                .map(p -> Arguments.of(EstadoPedido.valueOf(p[0]), EstadoPedido.valueOf(p[1])));
    }

    @ParameterizedTest
    @EnumSource(value = EstadoPedido.class, names = {"ENTREGADO", "CANCELADO"})
    void losEstadosFinalesNoTienenSalida(EstadoPedido terminal) {
        for (EstadoPedido destino : EstadoPedido.values()) {
            assertThat(terminal.puedeIrA(destino))
                    .as("un estado final no puede ir a %s", destino)
                    .isFalse();
        }
    }
}
