package com.liverpool.pedidos.pedido.adapter.out.pubsub;

import com.google.api.gax.core.NoCredentialsProvider;
import com.google.api.gax.grpc.InstantiatingGrpcChannelProvider;
import com.google.cloud.pubsub.v1.Publisher;
import com.google.protobuf.ByteString;
import com.google.pubsub.v1.PubsubMessage;
import com.google.pubsub.v1.TopicName;
import com.liverpool.pedidos.pedido.application.PublicadorEventos;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Adaptador del broker con el cliente nativo de Google (el BOM de Google lleva la
 * versión; spring-cloud-gcp quedó fuera por calendario de releases distinto al de
 * este parent). La publicación es bloqueante a propósito: el relay marca el
 * registro solo cuando el broker confirmó —se espera la confirmación del publish—,
 * así la entrega es al-menos-una-vez sin falsos marcados. La clave de orden es el
 * pedidoId —el orden que importa es el de cada pedido— y la ordenación debe estar
 * activada también en el tópico y la suscripción que declara Terraform (S9).
 *
 * Con `pedidos.pubsub.emulator-host` apuntando al emulador local, el editor habla
 * con él por canal sin TLS: mismo código, mismo contrato, distinto extremo.
 */
@Component
@ConditionalOnExpression("!'${pedidos.pubsub.project-id:}'.isEmpty()")
public class PubSubPublicador implements PublicadorEventos {

    private static final Duration ESPERA_CONFIRMACION = Duration.ofSeconds(10);

    private final String proyecto;
    private final String emulador;
    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, Publisher> editores = new ConcurrentHashMap<>();

    public PubSubPublicador(@Value("${pedidos.pubsub.project-id}") String proyecto,
                            @Value("${pedidos.pubsub.emulator-host:}") String emulador) {
        this.proyecto = proyecto;
        this.emulador = emulador;
    }

    @Override
    public void publicar(String topico, String claveOrden, Map<String, Object> payload) {
        try {
            Publisher editor = editores.computeIfAbsent(topico, this::abrirEditor);
            PubsubMessage mensaje = PubsubMessage.newBuilder()
                    .setData(ByteString.copyFromUtf8(json.writeValueAsString(payload)))
                    .setOrderingKey(claveOrden)
                    .build();
            editor.publish(mensaje).get(ESPERA_CONFIRMACION.toMillis(), TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            throw new PublicacionFallo(topico, e);
        }
    }

    private Publisher abrirEditor(String topico) {
        try {
            Publisher.Builder constructor = Publisher.newBuilder(TopicName.of(proyecto, topico))
                    .setEnableMessageOrdering(true);
            if (!emulador.isBlank()) {
                constructor.setEndpoint(emulador)
                        .setCredentialsProvider(NoCredentialsProvider.create())
                        .setChannelProvider(InstantiatingGrpcChannelProvider.newBuilder()
                                .setEndpoint(emulador)
                                .setChannelConfigurator(canal -> canal.usePlaintext())
                                .build());
            }
            return constructor.build();
        } catch (Exception e) {
            throw new PublicacionFallo(topico, e);
        }
    }

    @PreDestroy
    public void cerrar() {
        editores.values().forEach(editor -> {
            try {
                editor.shutdown();
            } catch (Exception ignorada) {
                // Cierre en apagado: el broker reenvía lo no confirmado y el relay re-intenta.
            }
        });
    }

    /** Fallo de publicación visto por el relay como reintento, no como pérdida. */
    public static class PublicacionFallo extends RuntimeException {
        PublicacionFallo(String topico, Exception causa) {
            super("no se pudo publicar en " + topico, causa);
        }
    }
}
