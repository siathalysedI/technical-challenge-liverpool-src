package com.liverpool.pedidos.pedido.adapter.in.pubsub;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.liverpool.pedidos.pedido.application.ConsumoEstadoCambiadoService;
import com.liverpool.pedidos.pedido.application.RegistroEventosProcesados;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * El listener del push: decodifica el sobre Base64, lo delega al consumo
 * idempotente y ackea con 200; un payload roto se responde con error para que la
 * suscripción reintente y, al agotar, suelte el mensaje al dead-letter —nunca se
 * descarta en silencio.
 */
class EstadoCambiadoListenerTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static class RegistroFake implements RegistroEventosProcesados {

        private final List<String> procesados = new ArrayList<>();
        private final Map<String, Long> versiones = new HashMap<>();

        @Override
        public boolean visto(String eventoId) {
            return procesados.contains(eventoId);
        }

        @Override
        public Optional<Long> ultimaVersionProcesada(String pedidoId) {
            return Optional.ofNullable(versiones.get(pedidoId));
        }

        @Override
        public void marcar(String eventoId, String pedidoId, long version, Instant cuando) {
            procesados.add(eventoId);
            versiones.merge(pedidoId, version, Math::max);
        }
    }

    private final RegistroFake registro = new RegistroFake();
    private final EstadoCambiadoListener listener =
            new EstadoCambiadoListener(new ConsumoEstadoCambiadoService(registro), JSON);

    private static String push(String sobreJson) {
        String data = Base64.getEncoder().encodeToString(sobreJson.getBytes());
        return "{\"message\":{\"data\":\"" + data + "\",\"messageId\":\"m-1\"},\"subscription\":\"s\"}";
    }

    private static String sobreEstado(String eventoId, String pedidoId, long version) {
        return "{\"eventoId\":\"" + eventoId + "\",\"tipoEvento\":\"EstadoCambiado\","
                + "\"pedidoId\":\"" + pedidoId + "\",\"version\":" + version
                + ",\"ocurrioEn\":\"2026-11-07T20:05:40Z\",\"data\":{\"estadoAnterior\":\"PAGADO\","
                + "\"estadoNuevo\":\"EN_PREPARACION\"}}";
    }

    @Test
    void decodificaElSobreYProcesaElEvento() throws IOException {
        ResponseEntity<Void> respuesta =
                listener.recibir(JSON.readTree(push(sobreEstado("e-1", "p-1", 3L))));
        assertThat(respuesta.getStatusCode().value()).isEqualTo(200);
        assertThat(registro.procesados).containsExactly("e-1");
    }

    @Test
    void elReenvioDelMismoEventoSeAckeaSinProcesarDosVeces() throws IOException {
        listener.recibir(JSON.readTree(push(sobreEstado("e-1", "p-1", 3L))));
        ResponseEntity<Void> segundo = listener.recibir(JSON.readTree(push(sobreEstado("e-1", "p-1", 3L))));
        assertThat(segundo.getStatusCode().value()).isEqualTo(200);
        assertThat(registro.procesados).hasSize(1);
    }

    @Test
    void unVersionViejaLlegaDesordenadaYSeDescarta() throws IOException {
        listener.recibir(JSON.readTree(push(sobreEstado("e-2", "p-1", 5L))));
        ResponseEntity<Void> desordenado =
                listener.recibir(JSON.readTree(push(sobreEstado("e-1", "p-1", 4L))));
        assertThat(desordenado.getStatusCode().value()).isEqualTo(200);
        assertThat(registro.procesados).containsExactly("e-2");
    }

    @Test
    void payloadMalformadoNoSeComeEnSilencio() throws IOException {
        assertThatThrownBy(() -> listener.recibir(JSON.readTree(push("{\"eventoId\":\"e-1\"}"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("pedidoId");
    }

    @Test
    void pushSinMessageEsEntradaInvalida() throws IOException {
        assertThatThrownBy(() -> listener.recibir(JSON.readTree("{}")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
