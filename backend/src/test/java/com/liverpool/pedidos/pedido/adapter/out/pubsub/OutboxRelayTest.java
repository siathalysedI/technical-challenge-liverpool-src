package com.liverpool.pedidos.pedido.adapter.out.pubsub;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.liverpool.pedidos.pedido.application.BandejaOutbox;
import com.liverpool.pedidos.pedido.application.PublicadorEventos;
import com.liverpool.pedidos.pedido.application.RegistroOutbox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El relay con un fake del broker: lo confirmado se marca, lo rechazado suma
 * intento y no se marca, y un evento sin tópico en el contrato se deja a la
 * vista sin publicarse. La lógica es pura; la integración real con Pub/Sub
 * llega con Testcontainers y el emulador.
 * La captura de eventos depende de que cada clase corra sus pruebas en secuencia,
 * porque la aditividad del logger es estado global.
 */
class OutboxRelayTest {

    private static class BandejaFake implements BandejaOutbox {

        final List<String> marcados = new ArrayList<>();
        final List<String> intentosFallidos = new ArrayList<>();
        final List<Instant> podas = new ArrayList<>();
        List<RegistroOutbox> pendientes = List.of();

        @Override
        public List<RegistroOutbox> pendientes(int limite) {
            return pendientes;
        }

        @Override
        public void marcado(String id, Instant cuando) {
            marcados.add(id);
        }

        @Override
        public void reintentoFallido(String id) {
            intentosFallidos.add(id);
        }

        @Override
        public void podarPublicadosAntesDe(Instant corte) {
            podas.add(corte);
        }
    }

    private static class BrokerFake implements PublicadorEventos {

        final List<String> topicos = new ArrayList<>();
        final List<String> clavesOrden = new ArrayList<>();
        boolean fallar = false;

        @Override
        public void publicar(String topico, String claveOrden, Map<String, Object> payload) {
            if (fallar) {
                throw new RuntimeException("broker no disponible");
            }
            topicos.add(topico);
            clavesOrden.add(claveOrden);
        }
    }

    private static RegistroOutbox registro(String id, String tipo, String pedidoId) {
        return new RegistroOutbox(id, "e-" + id, tipo, pedidoId, 3L,
                Map.of("eventoId", "e-" + id), 0);
    }

    private final BandejaFake bandeja = new BandejaFake();
    private final BrokerFake broker = new BrokerFake();
    private final OutboxRelay relay = new OutboxRelay(bandeja, broker);

    private ListAppender<ILoggingEvent> captura;
    private Logger loggerRelay;
    private boolean aditivoOriginal;

    /** Captura lo que el relay registra: así se asertan los eventos y no ensucian la consola. */
    @BeforeEach
    void capturarLog() {
        loggerRelay = (Logger) LoggerFactory.getLogger(OutboxRelay.class);
        aditivoOriginal = loggerRelay.isAdditive();
        loggerRelay.setAdditive(false);
        captura = new ListAppender<>();
        captura.start();
        loggerRelay.addAppender(captura);
    }

    @AfterEach
    void soltarCaptura() {
        loggerRelay.detachAppender(captura);
        loggerRelay.setAdditive(aditivoOriginal);
        captura.stop();
    }

    @Test
    void publicaYMarcaLoQueElBrokerConfirmo() {
        relay.publicarLote(List.of(
                registro("ob-1", "PedidoCreado", "p-1"),
                registro("ob-2", "EstadoCambiado", "p-1")));
        assertThat(broker.topicos).containsExactly("pedidos.creado", "pedidos.estado-cambiado");
        assertThat(broker.clavesOrden).containsExactly("p-1", "p-1");
        assertThat(bandeja.marcados).containsExactly("ob-1", "ob-2");
        assertThat(bandeja.intentosFallidos).isEmpty();
        assertThat(captura.list).isEmpty();
    }

    @Test
    void falloDelBrokerSumaIntentoSinMarcar() {
        broker.fallar = true;
        relay.publicarLote(List.of(registro("ob-1", "EstadoCambiado", "p-1")));
        assertThat(bandeja.marcados).isEmpty();
        assertThat(bandeja.intentosFallidos).containsExactly("ob-1");
        // Un fallo de publicación se deja a la vista como aviso, con el intento que toca.
        assertThat(captura.list).singleElement().satisfies(evento -> {
            assertThat(evento.getLevel()).isEqualTo(Level.WARN);
            assertThat(evento.getFormattedMessage())
                    .contains("e-ob-1")
                    .contains("pedidos.estado-cambiado")
                    .contains("intento 1 a la vista");
        });
    }

    @Test
    void unFalloNoAbortaElRestoDelLote() {
        broker.fallar = true;
        List<RegistroOutbox> lote = new ArrayList<>(List.of(
                registro("ob-1", "EstadoCambiado", "p-1"),
                registro("ob-2", "EstadoCambiado", "p-2")));
        relay.publicarLote(lote);
        assertThat(bandeja.intentosFallidos).containsExactly("ob-1", "ob-2");
        assertThat(captura.list).hasSize(2).allSatisfy(evento -> {
            assertThat(evento.getLevel()).isEqualTo(Level.WARN);
            assertThat(evento.getFormattedMessage()).contains("intento 1 a la vista");
        });

        broker.fallar = false;
        relay.publicarLote(List.of(registro("ob-3", "EstadoCambiado", "p-3")));
        assertThat(bandeja.marcados).containsExactly("ob-3");
        assertThat(captura.list).hasSize(2);
    }

    @Test
    void eventoSinTopicoEnElContratoSeDejaAVista() {
        relay.publicarLote(List.of(registro("ob-9", "PedidoModificado", "p-1")));
        assertThat(broker.topicos).isEmpty();
        assertThat(bandeja.marcados).isEmpty();
        assertThat(bandeja.intentosFallidos).isEmpty();
        // Un tipo fuera del contrato es un error de programación: se registra como tal.
        assertThat(captura.list).singleElement().satisfies(evento -> {
            assertThat(evento.getLevel()).isEqualTo(Level.ERROR);
            assertThat(evento.getFormattedMessage())
                    .contains("PedidoModificado")
                    .contains("sin tópico en el contrato");
        });
    }

    @Test
    void elCicloTomaPendientesDeLaBandeja() {
        bandeja.pendientes = List.of(registro("ob-4", "EstadoCambiado", "p-4"));
        relay.publicarPendientes();
        assertThat(bandeja.marcados).containsExactly("ob-4");
        assertThat(captura.list).isEmpty();
    }

    @Test
    void sinBandejaAccesibleElCicloNoRevienta() {
        bandeja.pendientes = null;
        relay.publicarPendientes();
        assertThat(bandeja.marcados).isEmpty();
        // El ciclo perdido se avisa; el evento no se pierde porque sigue en la bandeja.
        assertThat(captura.list).singleElement().satisfies(evento -> {
            assertThat(evento.getLevel()).isEqualTo(Level.WARN);
            assertThat(evento.getFormattedMessage())
                    .contains("ciclo de relay sin bandeja disponible")
                    .contains("NullPointerException");
        });
    }
}
