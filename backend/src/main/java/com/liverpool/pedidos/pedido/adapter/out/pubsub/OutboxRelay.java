package com.liverpool.pedidos.pedido.adapter.out.pubsub;

import com.liverpool.pedidos.pedido.application.BandejaOutbox;
import com.liverpool.pedidos.pedido.application.PublicadorEventos;
import com.liverpool.pedidos.pedido.application.RegistroOutbox;
import com.liverpool.pedidos.pedido.domain.evento.EstadoCambiado;
import com.liverpool.pedidos.pedido.domain.evento.PedidoCreado;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Relay del outbox: lee pendientes, publica y marca solo tras la confirmación del
 * broker (al-menos-una-vez). Los reintentos los da el propio ciclo; el límite de
 * intentos deja el registro a la vista para el runbook, nunca lo borra. La poda
 * corre cada varios ciclos y solo alcanza lo publicado fuera de la ventana de
 * retención de 24 h (docs/architecture/08--MODELO-MONGO.md).
 */
@Component
@ConditionalOnExpression("!'${pedidos.pubsub.project-id:}'.isEmpty()")
public class OutboxRelay {

    static final Map<String, String> TOPICOS = Map.of(
            PedidoCreado.TIPO, "pedidos.creado",
            EstadoCambiado.TIPO, "pedidos.estado-cambiado");

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int LOTE = 50;
    private static final Duration RETENCION_PUBLICADOS = Duration.ofHours(24);

    private final BandejaOutbox bandeja;
    private final PublicadorEventos eventos;
    private long ciclos;

    public OutboxRelay(BandejaOutbox bandeja, PublicadorEventos eventos) {
        this.bandeja = bandeja;
        this.eventos = eventos;
    }

    @Scheduled(fixedDelayString = "${pedidos.outbox.relay-cada-ms:5000}")
    public void publicarPendientes() {
        try {
            publicarLote(bandeja.pendientes(LOTE));
        } catch (RuntimeException e) {
            // Sin bandeja accesible el ciclo se pierde, no se pierde el evento:
            // los pendientes siguen ahí para el siguiente intento.
            log.warn("ciclo de relay sin bandeja disponible: {}", e.toString());
        }
        if (++ciclos % 12 == 0) {
            try {
                bandeja.podarPublicadosAntesDe(Instant.now().minus(RETENCION_PUBLICADOS));
            } catch (RuntimeException e) {
                log.warn("poda de outbox falló, se reintenta el próximo ciclo: {}", e.toString());
            }
        }
    }

    /**
     * Un fallo de broker no aborta el lote: lo publicado queda marcado y el resto
     * suma intento para la próxima vuelta.
     */
    void publicarLote(List<RegistroOutbox> lote) {
        for (RegistroOutbox registro : lote) {
            String topico = TOPICOS.get(registro.tipoEvento());
            if (topico == null) {
                log.error("evento {} sin tópico en el contrato; se deja a la vista sin reintentar",
                        registro.tipoEvento());
                continue;
            }
            try {
                eventos.publicar(topico, registro.pedidoId(), registro.payload());
                bandeja.marcado(registro.id(), Instant.now());
            } catch (RuntimeException e) {
                log.warn("no publicó {} en {}: intento {} a la vista",
                        registro.eventoId(), topico, registro.intentos() + 1);
                bandeja.reintentoFallido(registro.id());
            }
        }
    }
}
