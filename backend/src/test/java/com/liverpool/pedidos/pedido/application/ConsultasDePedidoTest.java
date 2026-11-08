package com.liverpool.pedidos.pedido.application;

import com.liverpool.pedidos.pedido.domain.Canal;
import com.liverpool.pedidos.pedido.domain.EstadoPedido;
import com.liverpool.pedidos.pedido.domain.LineaPedido;
import com.liverpool.pedidos.pedido.domain.Money;
import com.liverpool.pedidos.pedido.domain.Pedido;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Los casos de uso de consulta, finos: delegan en el puerto y solo aportan la
 * excepción de "no existe". La ventana de página y el orden por fecha los prueba
 * el repository en memoria, que reproduce la regla del adaptador Mongo.
 */
class ConsultasDePedidoTest {

    private static final Instant BASE = Instant.parse("2026-11-07T00:00:00Z");

    private final PedidoRepositoryEnMemoria pedidos = new PedidoRepositoryEnMemoria();
    private final ObtenerPedidoService obtener = new ObtenerPedidoService(pedidos);
    private final BuscarPedidosService buscar = new BuscarPedidosService(pedidos);

    private void guardar(String id, String clienteId, EstadoPedido estado, Instant creadoEn) {
        Pedido pedido = Pedido.reconstituir(id, clienteId, Canal.APP, null, estado,
                List.of(new LineaPedido("sku-1", 1, Money.de(new BigDecimal("10.00")))),
                1L, creadoEn, creadoEn);
        pedidos.guardarCondicionado(pedido, 0L);
    }

    @Test
    void obtenerDevuelveElPedidoOlanzaInexistente() {
        guardar("p-1", "c-1", EstadoPedido.CREADO, BASE);
        assertThat(obtener.obtener("p-1").id()).isEqualTo("p-1");
        assertThatThrownBy(() -> obtener.obtener("p-404"))
                .isInstanceOf(PedidoInexistenteException.class);
    }

    @Test
    void laBusquedaFiltraPorClienteEstadoYRango() {
        guardar("p-1", "c-1", EstadoPedido.PAGADO, BASE.plusSeconds(10));
        guardar("p-2", "c-1", EstadoPedido.CREADO, BASE.plusSeconds(20));
        guardar("p-3", "c-2", EstadoPedido.PAGADO, BASE.plusSeconds(30));

        var porCliente = buscar.buscar(new CriteriosBusqueda("c-1", null, null, null), new Pagina(0, 10));
        assertThat(porCliente.contenido()).extracting(Pedido::id).containsExactly("p-2", "p-1");
        assertThat(porCliente.totalElementos()).isEqualTo(2L);

        var porEstado = buscar.buscar(new CriteriosBusqueda("c-1", EstadoPedido.PAGADO, null, null), new Pagina(0, 10));
        assertThat(porEstado.contenido()).extracting(Pedido::id).containsExactly("p-1");

        var porRango = buscar.buscar(new CriteriosBusqueda("c-1", null,
                BASE.plusSeconds(15), BASE.plusSeconds(25)), new Pagina(0, 10));
        assertThat(porRango.contenido()).extracting(Pedido::id).containsExactly("p-2");
    }

    @Test
    void laPaginaCortaElResultadoYConservaElTotal() {
        for (int i = 0; i < 5; i++) {
            guardar("p-" + i, "c-1", EstadoPedido.CREADO, BASE.plusSeconds(i));
        }
        var segunda = buscar.buscar(new CriteriosBusqueda("c-1", null, null, null), new Pagina(1, 2));
        assertThat(segunda.contenido()).extracting(Pedido::id).containsExactly("p-2", "p-1");
        assertThat(segunda.totalElementos()).isEqualTo(5L);
        assertThat(segunda.pagina()).isEqualTo(new Pagina(1, 2));
    }
}
