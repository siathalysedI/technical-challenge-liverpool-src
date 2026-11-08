package com.liverpool.pedidos.pedido.application;

import com.liverpool.pedidos.pedido.domain.Canal;
import com.liverpool.pedidos.pedido.domain.LineaPedido;
import com.liverpool.pedidos.pedido.domain.Pedido;
import com.liverpool.pedidos.pedido.domain.evento.EventoDeDominio;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Caso de uso de alta. Idempotente por Idempotency-Key: si la clave ya está
 * registrada con la misma huella, devuelve el pedido original sin crear otro;
 * si la huella difiere, es una colisión y lanza ConflictoIdempotenciaException.
 * El pedido, su entrada de idempotencia y el evento al outbox se escriben juntos:
 * el adaptador Mongo los mete en la misma transacción (ADR-003).
 */
public class CrearPedidoService {

    private final PedidoRepository pedidos;
    private final RegistroIdempotencia idempotencia;
    private final PublicadorOutbox outbox;

    public CrearPedidoService(PedidoRepository pedidos,
                              RegistroIdempotencia idempotencia,
                              PublicadorOutbox outbox) {
        this.pedidos = Objects.requireNonNull(pedidos);
        this.idempotencia = Objects.requireNonNull(idempotencia);
        this.outbox = Objects.requireNonNull(outbox);
    }

    public Pedido crear(String claveIdempotencia, String clienteId, Canal canal,
                        String tiendaId, List<LineaPedido> lineas, Instant cuando) {
        if (claveIdempotencia == null || claveIdempotencia.isBlank()) {
            throw new IllegalArgumentException("la creación exige Idempotency-Key");
        }
        String huella = huella(clienteId, canal, tiendaId, lineas);

        Optional<RegistroIdempotencia.Entrada> conocida = idempotencia.buscar(claveIdempotencia);
        if (conocida.isPresent()) {
            if (!conocida.get().huella().equals(huella)) {
                throw new ConflictoIdempotenciaException(claveIdempotencia);
            }
            return conocida.get().pedido();
        }

        Pedido pedido = Pedido.crear("p-" + UUID.randomUUID(), clienteId, canal, tiendaId, lineas, cuando);
        pedidos.guardarCondicionado(pedido, 0L);
        idempotencia.guardar(claveIdempotencia, huella, pedido);
        entregarAlOutbox(pedido);
        return pedido;
    }

    /**
     * Huella canónica del payload: mismo contenido produce la misma cadena, así la
     * reutilización de la clave se resuelve comparando huellas.
     */
    private static String huella(String clienteId, Canal canal, String tiendaId, List<LineaPedido> lineas) {
        String lineasHuella = lineas.stream()
                .map(l -> l.sku() + ":" + l.cantidad() + ":" + l.precio().centavos())
                .collect(Collectors.joining(","));
        return clienteId + "|" + canal + "|" + (tiendaId == null ? "" : tiendaId) + "|" + lineasHuella;
    }

    private void entregarAlOutbox(Pedido pedido) {
        for (EventoDeDominio evento : pedido.eventosPendientes()) {
            outbox.publicar(evento);
        }
        pedido.vaciarEventosPendientes();
    }
}
