package com.liverpool.pedidos.pedido.adapter.in.pubsub;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.liverpool.pedidos.pedido.application.ConsumoEstadoCambiadoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Base64;

/**
 * Consumidor de EstadoCambiado por push (el patrón idempotente de ADR-003 que los
 * demás equipos replican). Pub/Sub empuja el sobre {message:{data:base64}} hacia
 * esta ruta; el listener decodifica, toma los campos del envelope y delega la
 * decisión en el servicio de consumo: duplicado por eventoId o versión menor a la
 * ya procesada se ackea sin efecto. Un 200 confirma; cualquier no-200 devuelve el
 * mensaje al retry de la suscripción y, agotados los intentos, al dead-letter que
 * declara Terraform (pedidos-evento-dlq) —por eso un payload malformado responde
 * error en lugar de tragárselo en silencio.
 *
 * La ruta vive fuera del filtro OIDC de negocio: la autenticación del push la da
 * Cloud Run (IAM del servicio con su service account), no el scope de pedido; el
 * detalle de ingress se aterriza con la suscripción en S9.
 */
@RestController
@RequestMapping("/eventos")
public class EstadoCambiadoListener {

    private static final Logger log = LoggerFactory.getLogger(EstadoCambiadoListener.class);

    private final ConsumoEstadoCambiadoService consumo;
    private final ObjectMapper json;

    public EstadoCambiadoListener(ConsumoEstadoCambiadoService consumo, ObjectMapper json) {
        this.consumo = consumo;
        this.json = json;
    }

    @PostMapping("/estado-cambiado")
    public ResponseEntity<Void> recibir(@RequestBody JsonNode push) {
        JsonNode mensaje = push.path("message");
        if (mensaje.isMissingNode()) {
            throw new IllegalArgumentException("el push no trae message");
        }
        JsonNode sobre;
        try {
            String data = new String(Base64.getDecoder().decode(mensaje.path("data").asText()));
            sobre = json.readTree(data);
        } catch (IllegalArgumentException | java.io.IOException e) {
            throw new IllegalArgumentException("el data del mensaje no es un sobre Base64/JSON válido", e);
        }
        String eventoId = requerido(sobre, "eventoId");
        String pedidoId = requerido(sobre, "pedidoId");
        long version = sobre.path("version").asLong(-1L);
        if (version < 0) {
            throw new IllegalArgumentException("el sobre necesita version");
        }
        ConsumoEstadoCambiadoService.Resultado resultado =
                consumo.consumir(eventoId, pedidoId, version, Instant.now());
        switch (resultado) {
            case DUPLICADO -> log.info("evento {} duplicado: se ackea sin efecto", eventoId);
            case VERSION_DESCARTADA -> log.info("evento {} de {} en versión {} ya superado: se descarta",
                    eventoId, pedidoId, version);
            case PROCESADO -> log.info("evento {} de {} versión {} procesado", eventoId, pedidoId, version);
        }
        return ResponseEntity.ok().build();
    }

    private static String requerido(JsonNode sobre, String campo) {
        String valor = sobre.path(campo).asText(null);
        if (valor == null || valor.isBlank()) {
            throw new IllegalArgumentException("el sobre necesita " + campo);
        }
        return valor;
    }
}
