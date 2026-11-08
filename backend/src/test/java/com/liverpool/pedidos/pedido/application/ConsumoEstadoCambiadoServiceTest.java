package com.liverpool.pedidos.pedido.application;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * El consumidor idempotente de ADR-003 probado con un registro en memoria: el
 * mismo eventoId no se procesa dos veces, una versión menor o igual a la última
 * procesada para ese pedido se descarta, y el resto se marca.
 */
class ConsumoEstadoCambiadoServiceTest {

    private static final Instant T0 = Instant.parse("2026-11-07T20:05:40Z");

    private static class RegistroEnMemoria implements RegistroEventosProcesados {

        private final Map<String, Long> marcas = new HashMap<>();
        private final List<String> vistos = new ArrayList<>();

        @Override
        public boolean visto(String eventoId) {
            return vistos.contains(eventoId);
        }

        @Override
        public Optional<Long> ultimaVersionProcesada(String pedidoId) {
            return Optional.ofNullable(marcas.get(pedidoId));
        }

        @Override
        public void marcar(String eventoId, String pedidoId, long version, Instant cuando) {
            vistos.add(eventoId);
            marcas.merge(pedidoId, version, Math::max);
        }
    }

    private final RegistroEnMemoria registro = new RegistroEnMemoria();
    private final ConsumoEstadoCambiadoService servicio = new ConsumoEstadoCambiadoService(registro);

    @Test
    void eventoNuevoSeProcesaYMarca() {
        ConsumoEstadoCambiadoService.Resultado resultado =
                servicio.consumir("e-1", "p-1", 2L, T0);
        assertThat(resultado).isEqualTo(ConsumoEstadoCambiadoService.Resultado.PROCESADO);
        assertThat(registro.vistos).containsExactly("e-1");
        assertThat(registro.marcas).containsEntry("p-1", 2L);
    }

    @Test
    void duplicadoPorEventoIdSeIgnoraSinVolverAMarcar() {
        servicio.consumir("e-1", "p-1", 2L, T0);
        ConsumoEstadoCambiadoService.Resultado segundo = servicio.consumir("e-1", "p-1", 2L, T0);
        assertThat(segundo).isEqualTo(ConsumoEstadoCambiadoService.Resultado.DUPLICADO);
        assertThat(registro.vistos).hasSize(1);
    }

    @Test
    void versionMenorQueLaUltimaProcesadaSeDescarta() {
        servicio.consumir("e-2", "p-1", 5L, T0);
        ConsumoEstadoCambiadoService.Resultado resultado = servicio.consumir("e-3", "p-1", 4L, T0);
        assertThat(resultado).isEqualTo(ConsumoEstadoCambiadoService.Resultado.VERSION_DESCARTADA);
        assertThat(registro.vistos).containsExactly("e-2");
    }

    @Test
    void versionIgualDeEventoDistintoTambienSeDescarta() {
        servicio.consumir("e-2", "p-1", 5L, T0);
        ConsumoEstadoCambiadoService.Resultado resultado = servicio.consumir("e-9", "p-1", 5L, T0);
        assertThat(resultado).isEqualTo(ConsumoEstadoCambiadoService.Resultado.VERSION_DESCARTADA);
    }

    @Test
    void versionMayorAvanzaAlPedido() {
        servicio.consumir("e-2", "p-1", 5L, T0);
        ConsumoEstadoCambiadoService.Resultado resultado = servicio.consumir("e-4", "p-1", 6L, T0);
        assertThat(resultado).isEqualTo(ConsumoEstadoCambiadoService.Resultado.PROCESADO);
        assertThat(registro.marcas).containsEntry("p-1", 6L);
    }

    @Test
    void sinEventoIdNoHayDedupePosible() {
        assertThatThrownBy(() -> servicio.consumir(" ", "p-1", 2L, T0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
