package com.liverpool.pedidos.pedido.adapter.out.pubsub;

import com.liverpool.pedidos.pedido.application.BandejaOutbox;
import com.liverpool.pedidos.pedido.application.PublicadorEventos;
import com.liverpool.pedidos.pedido.application.RegistroOutbox;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El relay con un fake del broker: lo confirmado se marca, lo rechazado suma
 * intento y no se marca, y un evento sin tópico en el contrato se deja a la
 * vista sin publicarse. La lógica es pura; la integración real con Pub/Sub
 * llega con Testcontainers y el emulador (S7).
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

    @Test
    void publicaYMarcaLoQueElBrokerConfirmo() {
        relay.publicarLote(List.of(
                registro("ob-1", "PedidoCreado", "p-1"),
                registro("ob-2", "EstadoCambiado", "p-1")));
        assertThat(broker.topicos).containsExactly("pedidos.creado", "pedidos.estado-cambiado");
        assertThat(broker.clavesOrden).containsExactly("p-1", "p-1");
        assertThat(bandeja.marcados).containsExactly("ob-1", "ob-2");
        assertThat(bandeja.intentosFallidos).isEmpty();
    }

    @Test
    void falloDelBrokerSumaIntentoSinMarcar() {
        broker.fallar = true;
        relay.publicarLote(List.of(registro("ob-1", "EstadoCambiado", "p-1")));
        assertThat(bandeja.marcados).isEmpty();
        assertThat(bandeja.intentosFallidos).containsExactly("ob-1");
    }

    @Test
    void unFalloNoAbortaElRestoDelLote() {
        broker.fallar = true;
        List<RegistroOutbox> lote = new ArrayList<>(List.of(
                registro("ob-1", "EstadoCambiado", "p-1"),
                registro("ob-2", "EstadoCambiado", "p-2")));
        relay.publicarLote(lote);
        assertThat(bandeja.intentosFallidos).containsExactly("ob-1", "ob-2");

        broker.fallar = false;
        relay.publicarLote(List.of(registro("ob-3", "EstadoCambiado", "p-3")));
        assertThat(bandeja.marcados).containsExactly("ob-3");
    }

    @Test
    void eventoSinTopicoEnElContratoSeDejaAVista() {
        relay.publicarLote(List.of(registro("ob-9", "PedidoModificado", "p-1")));
        assertThat(broker.topicos).isEmpty();
        assertThat(bandeja.marcados).isEmpty();
        assertThat(bandeja.intentosFallidos).isEmpty();
    }

    @Test
    void elCicloTomaPendientesDeLaBandeja() {
        bandeja.pendientes = List.of(registro("ob-4", "EstadoCambiado", "p-4"));
        relay.publicarPendientes();
        assertThat(bandeja.marcados).containsExactly("ob-4");
    }

    @Test
    void sinBandejaAccesibleElCicloNoRevienta() {
        bandeja.pendientes = null;
        relay.publicarPendientes();
        assertThat(bandeja.marcados).isEmpty();
    }
}
