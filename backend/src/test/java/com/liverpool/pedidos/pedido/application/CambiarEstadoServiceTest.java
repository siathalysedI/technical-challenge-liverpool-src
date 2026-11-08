package com.liverpool.pedidos.pedido.application;

import com.liverpool.pedidos.pedido.domain.Canal;
import com.liverpool.pedidos.pedido.domain.EstadoPedido;
import com.liverpool.pedidos.pedido.domain.LineaPedido;
import com.liverpool.pedidos.pedido.domain.Money;
import com.liverpool.pedidos.pedido.domain.Pedido;
import com.liverpool.pedidos.pedido.domain.TransicionInvalidaException;
import com.liverpool.pedidos.pedido.domain.evento.EstadoCambiado;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Cambio de estado con concurrencia optimista sobre doble en memoria: el caso de
 * uso decide el destino, la versión manda en la escritura y el conflicto no
 * publica nada (la regla de 409 del contrato).
 */
class CambiarEstadoServiceTest {

    private static final Instant T0 = Instant.parse("2026-11-07T18:42:10Z");
    private static final Instant T1 = Instant.parse("2026-11-07T19:00:00Z");

    private PedidoRepositoryEnMemoria pedidos;
    private OutboxRegistrada outbox;
    private CambiarEstadoService servicio;
    private Pedido pedido;

    @BeforeEach
    void preparar() {
        pedidos = new PedidoRepositoryEnMemoria();
        outbox = new OutboxRegistrada();
        servicio = new CambiarEstadoService(pedidos, outbox);
        pedido = Pedido.crear("p-0001", "c-104820", Canal.APP, "t-0231",
                List.of(new LineaPedido("1801234567890", 1, Money.de(new BigDecimal("1299.00")))), T0);
        pedidos.guardarCondicionado(pedido, 0L);
        outbox.publicar(pedido.eventosPendientes().get(0));
        pedido.vaciarEventosPendientes();
    }

    @Test
    void unaTransicionValidaPersisteSubeVersionYPublica() {
        Pedido resultado = servicio.cambiar("p-0001", EstadoPedido.PAGADO, 1L, T1);

        assertThat(resultado.estado()).isEqualTo(EstadoPedido.PAGADO);
        assertThat(resultado.version()).isEqualTo(2L);
        assertThat(pedidos.versionGuardada("p-0001")).isEqualTo(2L);
        assertThat(outbox.cantidadPublicados()).isEqualTo(2);
        EstadoCambiado publicado = (EstadoCambiado) outbox.publicados().get(1);
        assertThat(publicado.estadoAnterior()).isEqualTo(EstadoPedido.CREADO);
        assertThat(publicado.estadoNuevo()).isEqualTo(EstadoPedido.PAGADO);
        assertThat(publicado.version()).isEqualTo(2L);
        assertThat(publicado.pedidoId()).isEqualTo("p-0001");
    }

    @Test
    void versionDesactualizadaNoEscribeNiPublica() {
        servicio.cambiar("p-0001", EstadoPedido.PAGADO, 1L, T1);
        int eventosHastaAhi = outbox.cantidadPublicados();

        // transición válida desde PAGADO, pero con la versión vieja (1 en vez de 2)
        assertThatThrownBy(() -> servicio.cambiar("p-0001", EstadoPedido.EN_PREPARACION, 1L, T1))
                .isInstanceOf(ConflictoVersionException.class);

        assertThat(outbox.cantidadPublicados())
                .as("un guardado rechazado no deja evento en el outbox")
                .isEqualTo(eventosHastaAhi);
        assertThat(pedidos.versionGuardada("p-0001")).isEqualTo(2L);
    }

    @Test
    void transicionNoAutorizadaSeRechazaAntesDeGuardar() {
        assertThatThrownBy(() -> servicio.cambiar("p-0001", EstadoPedido.LISTO_PARA_RECOGER, 1L, T1))
                .isInstanceOf(TransicionInvalidaException.class);

        assertThat(pedido.estado()).isEqualTo(EstadoPedido.CREADO);
        assertThat(pedido.version()).isEqualTo(1L);
        assertThat(outbox.cantidadPublicados()).isEqualTo(1);
    }

    @Test
    void volverACreadoNoEsUnaTransicion() {
        assertThatThrownBy(() -> servicio.cambiar("p-0001", EstadoPedido.CREADO, 1L, T1))
                .isInstanceOf(TransicionInvalidaException.class);
    }

    @Test
    void pedidoInexistenteSeReportaComoTal() {
        assertThatThrownBy(() -> servicio.cambiar("p-0999", EstadoPedido.PAGADO, 1L, T1))
                .isInstanceOf(PedidoInexistenteException.class);
    }

    @Test
    void elCaminoLargoDelContratoFuncionaPasoAPaso() {
        servicio.cambiar("p-0001", EstadoPedido.PAGADO, 1L, T1);
        servicio.cambiar("p-0001", EstadoPedido.EN_PREPARACION, 2L, T1);
        servicio.cambiar("p-0001", EstadoPedido.LISTO_PARA_RECOGER, 3L, T1);
        Pedido entregado = servicio.cambiar("p-0001", EstadoPedido.ENTREGADO, 4L, T1);

        assertThat(entregado.estado()).isEqualTo(EstadoPedido.ENTREGADO);
        assertThat(entregado.version()).isEqualTo(5L);
        assertThat(outbox.cantidadPublicados()).isEqualTo(5);
        assertThat(pedidos.versionGuardada("p-0001")).isEqualTo(5L);
    }
}
