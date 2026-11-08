package com.liverpool.pedidos.pedido.adapter.out.pubsub;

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

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Adaptador del broker con el cliente nativo de Google (el BOM de Google lleva la
 * versión; spring-cloud-gcp quedó fuera por calendario de releases distinto al de
 * este parent). La publicación es bloqueante a propósito: el relay marca el
 * registro solo cuando el broker confirmó, así la entrega es al-menos-una-vez sin
 * falsos marcados. La clave de orden es el pedidoId —el orden que importa es el de
 * cada pedido— y la ordenación debe estar activada también en el tópico y la
 * suscripción que declara Terraform (S9).
 */
@Component
@ConditionalOnExpression("!'${pedidos.pubsub.project-id:}'.isEmpty()")
public class PubSubPublicador implements PublicadorEventos {

    private final String proyecto;
    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, Publisher> editores = new ConcurrentHashMap<>();

    public PubSubPublicador(@Value("${pedidos.pubsub.project-id}") String proyecto) {
        this.proyecto = proyecto;
    }

    @Override
    public void publicar(String topico, String claveOrden, Map<String, Object> payload) {
        try {
            Publisher editor = editores.computeIfAbsent(topico, this::abrirEditor);
            PubsubMessage mensaje = PubsubMessage.newBuilder()
                    .setData(ByteString.copyFromUtf8(json.writeValueAsString(payload)))
                    .setOrderingKey(claveOrden)
                    .build();
            editor.publish(mensaje);
        } catch (Exception e) {
            throw new PublicacionFallo(topico, e);
        }
    }

    private Publisher abrirEditor(String topico) {
        try {
            return Publisher.newBuilder(TopicName.of(proyecto, topico))
                    .setEnableMessageOrdering(true)
                    .build();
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
