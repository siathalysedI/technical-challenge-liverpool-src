package com.liverpool.pedidos.pedido.application;

import com.liverpool.pedidos.pedido.domain.Canal;
import com.liverpool.pedidos.pedido.domain.EstadoPedido;
import com.liverpool.pedidos.pedido.domain.LineaPedido;
import com.liverpool.pedidos.pedido.domain.Money;
import com.liverpool.pedidos.pedido.domain.Pedido;
import com.liverpool.pedidos.pedido.domain.evento.PedidoCreado;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Idempotencia de la creación con dobles en memoria: la doble escritura es inocua
 * y la colisión de clave se rechaza sin dejar rastros (ADR-003 y openapi.yaml, 409).
 */
class CrearPedidoServiceTest {

    private static final Instant T0 = Instant.parse("2026-11-07T18:42:10Z");
    private static final String CLAVE = "a7f3c9e1-4b2d-4c88-9f0a-2d6e1c3b5a41";

    private PedidoRepositoryEnMemoria pedidos;
    private RegistroIdempotenciaEnMemoria idempotencia;
    private OutboxRegistrada outbox;
    private CrearPedidoService servicio;

    @BeforeEach
    void preparar() {
        pedidos = new PedidoRepositoryEnMemoria();
        idempotencia = new RegistroIdempotenciaEnMemoria();
        outbox = new OutboxRegistrada();
        servicio = new CrearPedidoService(pedidos, idempotencia, outbox);
    }

    private static List<LineaPedido> lineas() {
        return List.of(new LineaPedido("1801234567890", 1, Money.de(new BigDecimal("1299.00"))),
                new LineaPedido("1809876543210", 2, Money.de(new BigDecimal("499.50"))));
    }

    @Test
    void laPrimeraVezCreaPersisteYDejaElEventoEnOutbox() {
        Pedido pedido = servicio.crear(CLAVE, "c-104820", Canal.APP, "t-0231", lineas(), T0);

        assertThat(pedido.estado()).isEqualTo(EstadoPedido.CREADO);
        assertThat(pedido.version()).isEqualTo(1L);
        assertThat(pedido.total().centavos()).isEqualTo(229800L);
        assertThat(pedidos.cantidadGuardados()).isEqualTo(1);
        assertThat(pedidos.buscar(pedido.id())).contains(pedido);
        assertThat(idempotencia.cantidadClaves()).isEqualTo(1);
        assertThat(outbox.publicados()).hasSize(1);
        assertThat(outbox.publicados().get(0)).isInstanceOf(PedidoCreado.class);
        assertThat(pedido.eventosPendientes())
                .as("los eventos ya entregados al outbox no se reentregan")
                .isEmpty();
    }

    @Test
    void reenviarLaMismaClaveConElMismoCuerpoDevuelveElMismoPedido() {
        Pedido primero = servicio.crear(CLAVE, "c-104820", Canal.APP, "t-0231", lineas(), T0);
        Pedido reenvio = servicio.crear(CLAVE, "c-104820", Canal.APP, "t-0231", lineas(), T0);

        assertThat(reenvio.id()).isEqualTo(primero.id());
        assertThat(pedidos.cantidadGuardados()).isEqualTo(1);
        assertThat(idempotencia.cantidadClaves()).isEqualTo(1);
        assertThat(outbox.cantidadPublicados())
                .as("el reenvío no publica un segundo PedidoCreado")
                .isEqualTo(1);
    }

    @Test
    void laMismaClaveConDistintoClienteEsColision() {
        servicio.crear(CLAVE, "c-104820", Canal.APP, "t-0231", lineas(), T0);

        assertThatThrownBy(() -> servicio.crear(CLAVE, "c-999999", Canal.APP, "t-0231", lineas(), T0))
                .isInstanceOf(ConflictoIdempotenciaException.class);

        assertThat(pedidos.cantidadGuardados()).isEqualTo(1);
        assertThat(outbox.cantidadPublicados()).isEqualTo(1);
    }

    @Test
    void cambiarTiendaOCantidadTambienEsPayloadDistinto() {
        servicio.crear(CLAVE, "c-104820", Canal.APP, "t-0231", lineas(), T0);

        assertThatThrownBy(() ->
                servicio.crear(CLAVE, "c-104820", Canal.APP, "t-0999", lineas(), T0))
                .isInstanceOf(ConflictoIdempotenciaException.class);

        List<LineaPedido> masCantidad = List.of(
                new LineaPedido("1801234567890", 2, Money.de(new BigDecimal("1299.00"))),
                new LineaPedido("1809876543210", 2, Money.de(new BigDecimal("499.50"))));
        assertThatThrownBy(() ->
                servicio.crear(CLAVE, "c-104820", Canal.APP, "t-0231", masCantidad, T0))
                .isInstanceOf(ConflictoIdempotenciaException.class);

        assertThat(pedidos.cantidadGuardados()).isEqualTo(1);
    }

    @Test
    void sinClaveDeIdempotenciaNoHayCreacion() {
        assertThatThrownBy(() -> servicio.crear(null, "c-1", Canal.WEB, null, lineas(), T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> servicio.crear("  ", "c-1", Canal.WEB, null, lineas(), T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(pedidos.cantidadGuardados()).isZero();
    }
}
