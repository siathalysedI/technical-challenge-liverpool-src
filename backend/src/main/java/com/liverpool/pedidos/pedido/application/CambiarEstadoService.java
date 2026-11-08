package com.liverpool.pedidos.pedido.application;

import com.liverpool.pedidos.pedido.domain.EstadoPedido;
import com.liverpool.pedidos.pedido.domain.Pedido;
import com.liverpool.pedidos.pedido.domain.TransicionInvalidaException;
import com.liverpool.pedidos.pedido.domain.evento.EventoDeDominio;

import java.time.Instant;
import java.util.Objects;

/**
 * Caso de uso de cambio de estado con concurrencia optimista: el llamador envía la
 * versión que leyó y la escritura se condiciona a ella. Transición no autorizada:
 * TransicionInvalidaException (422 en REST). Versión desactualizada:
 * ConflictoVersionException (409), sin tocar el documento.
 */
public class CambiarEstadoService {

    private final PedidoRepository pedidos;
    private final PublicadorOutbox outbox;

    public CambiarEstadoService(PedidoRepository pedidos, PublicadorOutbox outbox) {
        this.pedidos = Objects.requireNonNull(pedidos);
        this.outbox = Objects.requireNonNull(outbox);
    }

    public Pedido cambiar(String pedidoId, EstadoPedido destino, long versionEsperada, Instant cuando) {
        Pedido pedido = pedidos.buscar(pedidoId).orElseThrow(() -> new PedidoInexistenteException(pedidoId));

        switch (destino) {
            case PAGADO -> pedido.pagar(cuando);
            case EN_PREPARACION -> pedido.preparar(cuando);
            case LISTO_PARA_RECOGER -> pedido.listoParaRecoger(cuando);
            case ENTREGADO -> pedido.entregar(cuando);
            case CANCELADO -> pedido.cancelar(cuando);
            // CREADO solo lo produce la fábrica; volver a él no es una transición.
            case CREADO -> throw new TransicionInvalidaException(pedido.estado(), destino);
        }

        pedidos.guardarCondicionado(pedido, versionEsperada);
        entregarAlOutbox(pedido);
        return pedido;
    }

    private void entregarAlOutbox(Pedido pedido) {
        for (EventoDeDominio evento : pedido.eventosPendientes()) {
            outbox.publicar(evento);
        }
        pedido.vaciarEventosPendientes();
    }
}
