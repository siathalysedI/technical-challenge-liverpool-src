package com.liverpool.pedidos.pedido.adapter.out.mongo;

import com.liverpool.pedidos.pedido.domain.Canal;
import com.liverpool.pedidos.pedido.domain.EstadoPedido;
import com.liverpool.pedidos.pedido.domain.LineaPedido;
import com.liverpool.pedidos.pedido.domain.Money;
import com.liverpool.pedidos.pedido.domain.Pedido;
import com.liverpool.pedidos.pedido.domain.evento.EstadoCambiado;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Las dos piezas del adaptador Mongo que son lógica pura y por tanto se prueban
 * sin contenedor: la ida y vuelta agregado↔documento (el total y la versión no se
 * pierden en la conversión) y la forma del sobre AsyncAPI que alimenta el relay.
 */
class ConversacionMongoTest {

    private static final Instant T0 = Instant.parse("2026-11-07T18:42:10Z");

    private static List<LineaPedido> lineas() {
        return List.of(
                new LineaPedido("1801234567890", 1, Money.de(new BigDecimal("1299.00"))),
                new LineaPedido("1809876543210", 2, Money.de(new BigDecimal("499.50"))));
    }

    @Test
    void documentoYAgregadoIdaYVueltaSinPerderNada() {
        Pedido original = Pedido.reconstituir("p-1", "c-1", Canal.APP, "t-0231",
                EstadoPedido.LISTO_PARA_RECOGER, lineas(), 4L, T0, T0.plusSeconds(60));
        Pedido recuperado = PedidoDocument.desde(original).aDominio();
        assertThat(recuperado).hasToString(original.toString());
        assertThat(recuperado.total().centavos()).isEqualTo(original.total().centavos());
        assertThat(recuperado.version()).isEqualTo(4L);
        assertThat(recuperado.estado()).isEqualTo(EstadoPedido.LISTO_PARA_RECOGER);
        assertThat(recuperado.lineas()).containsExactlyElementsOf(original.lineas());
        assertThat(recuperado.actualizadoEn()).isEqualTo(original.actualizadoEn());
    }

    @Test
    void losImportesDelDocumentoViajanConDosDecimales() {
        Pedido original = Pedido.reconstituir("p-1", "c-1", Canal.WEB, null,
                EstadoPedido.CREADO, lineas(), 1L, T0, T0);
        PedidoDocument documento = PedidoDocument.desde(original);
        assertThat(documento.getTotal()).isEqualByComparingTo("2298.00");
        assertThat(documento.getLineas()).extracting(PedidoDocument.LineaDocumento::getPrecio)
                .containsExactly(new BigDecimal("1299.00"), new BigDecimal("499.50"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void elSobreDeEstadoCambiadoCumpleAsyncApi() {
        EstadoCambiado evento = new EstadoCambiado("p-1", 3L,
                Instant.parse("2026-11-07T20:05:40Z"), EstadoPedido.PAGADO, EstadoPedido.EN_PREPARACION);
        Map<String, Object> sobre = OutboxRepository.sobre(evento);
        assertThat(sobre).containsOnlyKeys("eventoId", "tipoEvento", "pedidoId", "version", "ocurrioEn", "data");
        assertThat(sobre.get("tipoEvento")).isEqualTo("EstadoCambiado");
        assertThat(sobre.get("pedidoId")).isEqualTo("p-1");
        assertThat(sobre.get("version")).isEqualTo(3L);
        assertThat(sobre.get("ocurrioEn")).isEqualTo("2026-11-07T20:05:40Z");
        assertThat((Map<String, Object>) sobre.get("data"))
                .containsEntry("estadoAnterior", "PAGADO")
                .containsEntry("estadoNuevo", "EN_PREPARACION");
    }

    @Test
    @SuppressWarnings("unchecked")
    void elSobreDePedidoCreadoLlevaLaInstantaneaDelAlta() {
        Pedido pedido = Pedido.crear("p-9", "c-9", Canal.APP, "t-1", lineas(), T0);
        Map<String, Object> sobre = OutboxRepository.sobre(pedido.eventosPendientes().get(0));
        assertThat(sobre.get("tipoEvento")).isEqualTo("PedidoCreado");
        assertThat(sobre.get("version")).isEqualTo(1L);
        Map<String, Object> datos = (Map<String, Object>) sobre.get("data");
        assertThat(datos).containsEntry("clienteId", "c-9")
                .containsEntry("canal", "APP")
                .containsEntry("estado", "CREADO")
                .containsEntry("tiendaId", "t-1");
        List<Map<String, Object>> lineasDatos = (List<Map<String, Object>>) datos.get("lineas");
        assertThat(lineasDatos).hasSize(2);
        assertThat(lineasDatos.get(1)).containsEntry("sku", "1809876543210")
                .containsEntry("cantidad", 2);
        assertThat((BigDecimal) lineasDatos.get(1).get("precio")).isEqualByComparingTo("499.50");
    }
}
