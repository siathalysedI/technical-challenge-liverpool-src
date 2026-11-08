package com.liverpool.pedidos.pedido.application;

import java.util.Map;

/**
 * Registro ya persistido en la bandeja de salida, listo para el relay. El payload
 * es el sobre de asyncapi.yaml: eventoId, tipoEvento, pedidoId, version, ocurrioEn
 * y data, serializable tal cual al broker.
 */
public record RegistroOutbox(String id, String eventoId, String tipoEvento, String pedidoId,
                             long versionAgregado, Map<String, Object> payload, int intentos) {
}
