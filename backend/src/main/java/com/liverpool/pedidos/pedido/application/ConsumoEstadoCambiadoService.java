package com.liverpool.pedidos.pedido.application;

import java.time.Instant;
import java.util.Objects;

/**
 * Consumo idempotente de un evento de pedido (estado que consume ADR-003):
 * duplicado por eventoId se ignora; versión menor o igual a la última procesada
 * para ese pedido se descarta —el único orden que sostiene el negocio es el de
 * cada pedido—; el resto se marca como procesado. El llamador (el listener) hace
 * ack en los tres casos: solo un fallo del efecto de negocio debe reintentarse.
 */
public class ConsumoEstadoCambiadoService {

    public enum Resultado {
        PROCESADO, DUPLICADO, VERSION_DESCARTADA
    }

    private final RegistroEventosProcesados registro;

    public ConsumoEstadoCambiadoService(RegistroEventosProcesados registro) {
        this.registro = Objects.requireNonNull(registro);
    }

    public Resultado consumir(String eventoId, String pedidoId, long version, Instant cuando) {
        if (eventoId == null || eventoId.isBlank()) {
            throw new IllegalArgumentException("el evento necesita eventoId para deduplicar");
        }
        if (registro.visto(eventoId)) {
            return Resultado.DUPLICADO;
        }
        if (registro.ultimaVersionProcesada(pedidoId).filter(ultima -> version <= ultima).isPresent()) {
            return Resultado.VERSION_DESCARTADA;
        }
        registro.marcar(eventoId, pedidoId, version, cuando);
        return Resultado.PROCESADO;
    }
}
