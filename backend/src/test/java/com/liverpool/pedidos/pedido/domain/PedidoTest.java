package com.liverpool.pedidos.pedido.domain;

import com.liverpool.pedidos.pedido.domain.evento.EstadoCambiado;
import com.liverpool.pedidos.pedido.domain.evento.EventoDeDominio;
import com.liverpool.pedidos.pedido.domain.evento.PedidoCreado;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * El agregado: invariante de líneas, total exacto en centavos, versión que sube
 * por transición y eventos que cada paso deja registrados. Las matrices están
 * escritas a mano contra el contrato, no derivadas de la implementación.
 */
class PedidoTest {

    private static final Instant T0 = Instant.parse("2026-11-07T18:42:10Z");
    private static final Instant T1 = Instant.parse("2026-11-07T19:00:00Z");

    private static final BiConsumer<Pedido, Instant> PAGAR = Pedido::pagar;
    private static final BiConsumer<Pedido, Instant> PREPARAR = Pedido::preparar;
    private static final BiConsumer<Pedido, Instant> LISTO = Pedido::listoParaRecoger;
    private static final BiConsumer<Pedido, Instant> ENTREGAR = Pedido::entregar;
    private static final BiConsumer<Pedido, Instant> CANCELAR = Pedido::cancelar;
    private static final List<BiConsumer<Pedido, Instant>> TODAS =
            List.of(PAGAR, PREPARAR, LISTO, ENTREGAR, CANCELAR);

    /** Acciones permitidas por estado: son las aristas fijadas por el contrato. */
    private static final Map<EstadoPedido, List<BiConsumer<Pedido, Instant>>> PERMITIDAS = Map.of(
            EstadoPedido.CREADO, List.of(PAGAR, CANCELAR),
            EstadoPedido.PAGADO, List.of(PREPARAR, CANCELAR),
            EstadoPedido.EN_PREPARACION, List.of(LISTO),
            EstadoPedido.LISTO_PARA_RECOGER, List.of(ENTREGAR),
            EstadoPedido.ENTREGADO, List.of(),
            EstadoPedido.CANCELADO, List.of());

    private static List<LineaPedido> lineasEjemplo() {
        return List.of(
                new LineaPedido("1801234567890", 1, Money.de(new BigDecimal("1299.00"))),
                new LineaPedido("1809876543210", 2, Money.de(new BigDecimal("499.50"))));
    }

    private static Pedido pedidoEjemplo() {
        return Pedido.crear("p-ejemplo", "c-104820", Canal.APP, "t-0231", lineasEjemplo(), T0);
    }

    /** Lleva un pedido al estado indicado siguiendo el camino del contrato. */
    private static Pedido pedidoEn(EstadoPedido estado) {
        Pedido pedido = pedidoEjemplo();
        switch (estado) {
            case PAGADO -> pedido.pagar(T1);
            case EN_PREPARACION -> {
                pedido.pagar(T1);
                pedido.preparar(T1);
            }
            case LISTO_PARA_RECOGER -> {
                pedido.pagar(T1);
                pedido.preparar(T1);
                pedido.listoParaRecoger(T1);
            }
            case ENTREGADO -> {
                pedido.pagar(T1);
                pedido.preparar(T1);
                pedido.listoParaRecoger(T1);
                pedido.entregar(T1);
            }
            case CANCELADO -> pedido.cancelar(T1);
            case CREADO -> {
            }
        }
        pedido.vaciarEventosPendientes();
        return pedido;
    }

    @Test
    void todaCombinacionDeEstadoYaccionCoincideConLaTablaDelContrato() {
        for (EstadoPedido desde : EstadoPedido.values()) {
            for (BiConsumer<Pedido, Instant> accion : TODAS) {
                Pedido pedido = pedidoEn(desde);
                boolean permitida = PERMITIDAS.get(desde).contains(accion);
                if (permitida) {
                    assertThatCode(() -> accion.accept(pedido, T1))
                            .as("desde %s la acción está autorizada", desde)
                            .doesNotThrowAnyException();
                    assertThat(pedido.estado()).isNotEqualTo(desde);
                } else {
                    assertThatThrownBy(() -> accion.accept(pedido, T1))
                            .as("desde %s esta acción no está autorizada", desde)
                            .isInstanceOf(TransicionInvalidaException.class);
                    assertThat(pedido.version())
                            .as("el rechazo no mueve la versión")
                            .isEqualTo(pedidoEn(desde).version());
                    assertThat(pedido.eventosPendientes())
                            .as("el rechazo no registra eventos")
                            .isEmpty();
                }
            }
        }
    }

    static Stream<Arguments> transicionesDelContrato() {
        return Stream.of(
                Arguments.of(EstadoPedido.CREADO, EstadoPedido.PAGADO, PAGAR),
                Arguments.of(EstadoPedido.CREADO, EstadoPedido.CANCELADO, CANCELAR),
                Arguments.of(EstadoPedido.PAGADO, EstadoPedido.EN_PREPARACION, PREPARAR),
                Arguments.of(EstadoPedido.PAGADO, EstadoPedido.CANCELADO, CANCELAR),
                Arguments.of(EstadoPedido.EN_PREPARACION, EstadoPedido.LISTO_PARA_RECOGER, LISTO),
                Arguments.of(EstadoPedido.LISTO_PARA_RECOGER, EstadoPedido.ENTREGADO, ENTREGAR));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("transicionesDelContrato")
    void cadaTransicionValidaSubeLaVersionEnUno(EstadoPedido desde, EstadoPedido hacia,
                                                BiConsumer<Pedido, Instant> accion) {
        Pedido pedido = pedidoEn(desde);
        long versionAntes = pedido.version();

        accion.accept(pedido, T1);

        assertThat(pedido.estado()).isEqualTo(hacia);
        assertThat(pedido.version()).isEqualTo(versionAntes + 1);
        assertThat(pedido.actualizadoEn()).isEqualTo(T1);
        assertThat(pedido.eventosPendientes()).hasSize(1);
    }

    @ParameterizedTest
    @EnumSource(value = EstadoPedido.class, names = {"CREADO", "PAGADO"})
    void cancelarSoloTieneSentidoAntesDePreparar(EstadoPedido desde) {
        Pedido pedido = pedidoEn(desde);
        pedido.cancelar(T1);
        assertThat(pedido.estado()).isEqualTo(EstadoPedido.CANCELADO);
    }

    @ParameterizedTest
    @EnumSource(value = EstadoPedido.class, names = {"EN_PREPARACION", "LISTO_PARA_RECOGER", "ENTREGADO", "CANCELADO"})
    void cancelarDespuesDePrepararSeRechaza(EstadoPedido desde) {
        Pedido pedido = pedidoEn(desde);
        assertThatThrownBy(() -> pedido.cancelar(T1)).isInstanceOf(TransicionInvalidaException.class);
    }

    @Test
    void crearDejaPedidoEnCreadoVersionUnoConTotalExacto() {
        Pedido pedido = pedidoEjemplo();

        assertThat(pedido.id()).isEqualTo("p-ejemplo");
        assertThat(pedido.clienteId()).isEqualTo("c-104820");
        assertThat(pedido.canal()).isEqualTo(Canal.APP);
        assertThat(pedido.tiendaId()).isEqualTo("t-0231");
        assertThat(pedido.estado()).isEqualTo(EstadoPedido.CREADO);
        assertThat(pedido.version()).isEqualTo(1L);
        assertThat(pedido.creadoEn()).isEqualTo(T0);
        assertThat(pedido.total().centavos()).isEqualTo(229800L);
        assertThat(pedido.total().importe()).isEqualByComparingTo(new BigDecimal("2298.00"));
        assertThat(pedido.lineas()).hasSize(2);
    }

    @Test
    void laCreacionRegistraPedidoCreadoConSuInstantanea() {
        Pedido pedido = pedidoEjemplo();
        List<EventoDeDominio> eventos = pedido.eventosPendientes();

        assertThat(eventos).hasSize(1);
        assertThat(eventos.get(0)).isInstanceOf(PedidoCreado.class);
        PedidoCreado creado = (PedidoCreado) eventos.get(0);
        assertThat(creado.tipoEvento()).isEqualTo("PedidoCreado");
        assertThat(creado.pedidoId()).isEqualTo(pedido.id());
        assertThat(creado.version()).isEqualTo(1L);
        assertThat(creado.ocurrioEn()).isEqualTo(T0);
        assertThat(creado.clienteId()).isEqualTo("c-104820");
        assertThat(creado.canal()).isEqualTo(Canal.APP);
        assertThat(creado.estado()).isEqualTo(EstadoPedido.CREADO);
        assertThat(creado.tiendaId()).isEqualTo("t-0231");
        assertThat(creado.lineas()).isEqualTo(pedido.lineas());
        assertThat(creado.eventoId()).isNotBlank();
    }

    @Test
    void pagarRegistraEstadoCambiadoConVersionDos() {
        Pedido pedido = pedidoEjemplo();
        pedido.vaciarEventosPendientes();

        pedido.pagar(T1);

        List<EventoDeDominio> eventos = pedido.eventosPendientes();
        assertThat(eventos).hasSize(1);
        EstadoCambiado cambio = (EstadoCambiado) eventos.get(0);
        assertThat(cambio.tipoEvento()).isEqualTo("EstadoCambiado");
        assertThat(cambio.estadoAnterior()).isEqualTo(EstadoPedido.CREADO);
        assertThat(cambio.estadoNuevo()).isEqualTo(EstadoPedido.PAGADO);
        assertThat(cambio.version()).isEqualTo(2L);
        assertThat(cambio.pedidoId()).isEqualTo(pedido.id());
    }

    @Test
    void elCicloCompletoSumaUnaVersionYUnEventoPorPaso() {
        Pedido pedido = pedidoEjemplo();

        pedido.pagar(T1);
        pedido.preparar(T1);
        pedido.listoParaRecoger(T1);
        pedido.entregar(T1);

        assertThat(pedido.estado()).isEqualTo(EstadoPedido.ENTREGADO);
        assertThat(pedido.version()).isEqualTo(5L);
        List<EventoDeDominio> eventos = pedido.eventosPendientes();
        assertThat(eventos).hasSize(5);
        assertThat(eventos).extracting(EventoDeDominio::version).containsExactly(1L, 2L, 3L, 4L, 5L);
        assertThat(eventos).extracting(EventoDeDominio::tipoEvento)
                .containsExactly("PedidoCreado", "EstadoCambiado", "EstadoCambiado",
                        "EstadoCambiado", "EstadoCambiado");
        assertThat(eventos.stream().map(EventoDeDominio::eventoId).collect(Collectors.toSet()))
                .as("cada evento lleva un identificador único")
                .hasSize(5);
    }

    @Test
    void unPedidoSinLineasNoEsPedido() {
        assertThatThrownBy(() -> Pedido.crear("p-x", "c-1", Canal.WEB, null, List.of(), T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Pedido.crear("p-x", "c-1", Canal.WEB, null, null, T0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sinClienteOConLineasInvalidasNoHayPedido() {
        assertThatThrownBy(() -> Pedido.crear("p-x", " ", Canal.WEB, null, lineasEjemplo(), T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Pedido.crear("p-x", null, Canal.WEB, null, lineasEjemplo(), T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LineaPedido("sku-1", 0, Money.deCentavos(100L)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LineaPedido("sku-1", -2, Money.deCentavos(100L)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LineaPedido("  ", 1, Money.deCentavos(100L)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void elTotalEsLaSumaExactaDeSubtotalesEnCentavos() {
        LineaPedido barata = new LineaPedido("sku-a", 3, Money.de(new BigDecimal("19.99")));
        LineaPedido cara = new LineaPedido("sku-b", 1, Money.de(new BigDecimal("1000.01")));
        Pedido pedido = Pedido.crear("p-suma", "c-9", Canal.WEB, null, List.of(barata, cara), T0);

        assertThat(pedido.total().centavos()).isEqualTo(3 * 1999L + 100001L);
        assertThat(pedido.total().importe()).isEqualByComparingTo(new BigDecimal("1059.98"));
    }

    @Test
    void pedidoSinTiendaEsValido() {
        Pedido pedido = Pedido.crear("p-web", "c-2", Canal.WEB, null, lineasEjemplo(), T0);
        assertThat(pedido.tiendaId()).isNull();
        assertThat(((PedidoCreado) pedido.eventosPendientes().get(0)).tiendaId()).isNull();
    }

    @Test
    void lasLineasDelPedidoNoSePuedenModificarPorFuera() {
        Pedido pedido = pedidoEjemplo();
        assertThatThrownBy(() -> pedido.lineas().add(new LineaPedido("sku-2", 1, Money.CERO)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void vaciarDejaElPedidoSinEventosPendientes() {
        Pedido pedido = pedidoEjemplo();
        pedido.vaciarEventosPendientes();
        assertThat(pedido.eventosPendientes()).isEmpty();
    }

    @Test
    void reconstituirDevuelveElAgregadoComoQuedoGuardado() {
        Pedido pedido = Pedido.reconstituir("p-rec", "c-9", Canal.WEB, null,
                EstadoPedido.EN_PREPARACION, lineasEjemplo(), 3L, T0, T1);
        assertThat(pedido.estado()).isEqualTo(EstadoPedido.EN_PREPARACION);
        assertThat(pedido.version()).isEqualTo(3L);
        assertThat(pedido.actualizadoEn()).isEqualTo(T1);
        assertThat(pedido.eventosPendientes()).isEmpty();
    }

    @Test
    void reconstituirRechazaVersionesImposibles() {
        assertThatThrownBy(() -> Pedido.reconstituir("p-mala", "c-9", Canal.WEB, null,
                EstadoPedido.CREADO, lineasEjemplo(), 0L, T0, T1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
