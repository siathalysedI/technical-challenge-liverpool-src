package com.liverpool.pedidos.pedido.adapter.in.rest;

import com.liverpool.pedidos.pedido.application.CambiarEstadoService;
import com.liverpool.pedidos.pedido.application.CrearPedidoService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Instant;

/**
 * Entradas que mutan: alta idempotente y cambio de estado con versión leída. El
 * controlador solo translate HTTP↔puerto; la máquina de estados, la huella de la
 * clave y la escritura condicionada viven en los servicios de aplicación. La
 * Idempotency-Key se exige aquí mismo con la cota del contrato: sin clave, sin alta.
 */
@Validated
@RestController
@RequestMapping("/pedidos")
public class PedidoController {

    private final CrearPedidoService crear;
    private final CambiarEstadoService cambiar;

    public PedidoController(CrearPedidoService crear, CambiarEstadoService cambiar) {
        this.crear = crear;
        this.cambiar = cambiar;
    }

    @PostMapping
    public ResponseEntity<PedidoResponse> crear(
            @RequestHeader("Idempotency-Key") @Size(min = 16, max = 128) String claveIdempotencia,
            @Valid @RequestBody PedidoCreacionRequest cuerpo) {
        var pedido = crear.crear(claveIdempotencia, cuerpo.clienteId(), cuerpo.canal(),
                cuerpo.tiendaId(), cuerpo.aLineasDominio(), Instant.now());
        return ResponseEntity.created(URI.create("/pedidos/" + pedido.id()))
                .body(PedidoResponse.from(pedido));
    }

    @PatchMapping("/{id}/estado")
    public ResponseEntity<PedidoResponse> cambiarEstado(@PathVariable String id,
                                                        @Valid @RequestBody CambioEstadoRequest cuerpo) {
        var pedido = cambiar.cambiar(id, cuerpo.estado(), cuerpo.versionEsperada(), Instant.now());
        return ResponseEntity.ok(PedidoResponse.from(pedido));
    }
}
