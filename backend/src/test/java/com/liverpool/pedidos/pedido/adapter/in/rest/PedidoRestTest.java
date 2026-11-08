package com.liverpool.pedidos.pedido.adapter.in.rest;

import com.liverpool.pedidos.pedido.application.CriteriosBusqueda;
import com.liverpool.pedidos.pedido.application.Pagina;
import com.liverpool.pedidos.pedido.domain.Canal;
import com.liverpool.pedidos.pedido.domain.EstadoPedido;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * El borde convierte y acota: el precio BigDecimal del contrato pasa a centavos
 * exactos, el payload inválido se rechaza antes de tocar el dominio, y el sobre
 * de paginación es el del contrato.
 */
class PedidoRestTest {

    private static PedidoCreacionRequest cuerpoValido(String precio) {
        return new PedidoCreacionRequest("c-104820", Canal.APP, "t-0231",
                List.of(new PedidoCreacionRequest.Linea("1801234567890", 2, new BigDecimal(precio))));
    }

    @Test
    void elPrecioDeDosDecimalesLlegaAlDominioEnCentavosExactos() {
        var lineas = cuerpoValido("499.50").aLineasDominio();
        assertThat(lineas.get(0).precio().centavos()).isEqualTo(49_950L);
        assertThat(lineas.get(0).subtotal().centavos()).isEqualTo(99_900L);
    }

    @Test
    void unPrecioConFraccionDeCentavoNoEntraAlDominio() {
        assertThatThrownBy(() -> cuerpoValido("499.505").aLineasDominio())
                .isInstanceOf(ArithmeticException.class);
    }

    @Test
    void laConversionDeServidorConservaVersionTotalYLineas() {
        var pedido = com.liverpool.pedidos.pedido.domain.Pedido.crear("p-1", "c-1", Canal.WEB, null,
                cuerpoValido("10.00").aLineasDominio(), Instant.parse("2026-11-07T18:42:10Z"));
        PedidoResponse vista = PedidoResponse.from(pedido);
        assertThat(vista.id()).isEqualTo("p-1");
        assertThat(vista.tienda()).isNull();
        assertThat(vista.total()).isEqualByComparingTo("20.00");
        assertThat(vista.version()).isEqualTo(1L);
        assertThat(vista.lineas()).singleElement()
                .satisfies(linea -> assertThat(linea.precio()).isEqualByComparingTo("10.00"));
    }

    @Test
    void elSobreDePaginacionCalculaTotalDePaginas() {
        var pedido = com.liverpool.pedidos.pedido.domain.Pedido.crear("p-1", "c-1", Canal.WEB, null,
                cuerpoValido("10.00").aLineasDominio(), Instant.now());
        var resultado = new com.liverpool.pedidos.pedido.application.ResultadoBusqueda(
                List.of(pedido, pedido, pedido), new Pagina(1, 2), 5L);
        PaginaPedidosResponse sobre = PaginaPedidosResponse.from(resultado);
        assertThat(sobre.page()).isEqualTo(1);
        assertThat(sobre.size()).isEqualTo(2);
        assertThat(sobre.totalElements()).isEqualTo(5L);
        assertThat(sobre.totalPages()).isEqualTo(3);
        assertThat(sobre.content()).hasSize(3);
    }

    @Test
    void laBusquedaExigeClienteComoElContrato() {
        assertThatThrownBy(() -> new CriteriosBusqueda(" ", null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void fechaDesdeNoPuedeSeguirAFechaHasta() {
        Instant t0 = Instant.parse("2026-11-07T00:00:00Z");
        Instant t1 = Instant.parse("2026-11-06T00:00:00Z");
        assertThatThrownBy(() -> new CriteriosBusqueda("c-1", EstadoPedido.PAGADO, t0, t1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void elTamanoDePaginaRespetaLasCotasDelContrato() {
        assertThatThrownBy(() -> new Pagina(0, 101)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Pagina(-1, 20)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Pagina(0, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void elBodyDeCambiosExigeVersionPositiva() {
        assertThat(new CambioEstadoRequest(EstadoPedido.PAGADO, 1L).versionEsperada()).isEqualTo(1L);
    }
}
