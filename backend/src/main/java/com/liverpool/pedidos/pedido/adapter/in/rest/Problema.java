package com.liverpool.pedidos.pedido.adapter.in.rest;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Cuerpo application/problem+json (RFC 7807) del contrato, con la lista de
 * errores por campo que openapi.yaml define para la validación.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Problema(
        String type,
        String title,
        int status,
        String detail,
        String instance,
        List<CampoError> errores) {

    public record CampoError(String campo, String mensaje) {
    }

    static Problema de(String tipo, String titulo, int status, String detail, String instance) {
        return new Problema(URI_BASE + "/errors/" + tipo, titulo, status, detail, instance, null);
    }

    static Problema validacion(String detail, String instance, List<CampoError> errores) {
        return new Problema(URI_BASE + "/errors/validacion",
                "La solicitud no pasa la validación de entrada", 400, detail, instance, errores);
    }

    private static final String URI_BASE = "https://api.liverpool-pedidos.example";
}
