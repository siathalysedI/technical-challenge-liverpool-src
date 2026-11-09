package com.liverpool.pedidos.pedido.adapter.in.rest;

import com.liverpool.pedidos.pedido.application.ConflictoIdempotenciaException;
import com.liverpool.pedidos.pedido.application.ConflictoVersionException;
import com.liverpool.pedidos.pedido.application.PedidoInexistenteException;
import com.liverpool.pedidos.pedido.domain.EstadoPedido;
import com.liverpool.pedidos.pedido.domain.TransicionInvalidaException;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.lang.reflect.Proxy;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * La correspondencia excepción→respuesta que promete openapi.yaml, probada sin
 * arrancar el contexto: conflicto de versión y colisión de clave 409, transición
 * inválida 422 con la frase del contrato, inexistente 404, y las reglas del
 * dominio que el agregado lanza (IllegalArgumentException) como 400.
 * La captura de eventos depende de que cada clase corra sus pruebas en secuencia,
 * porque la aditividad del logger es estado global.
 */
class ManejadorErroresRestTest {

    private final ManejadorErroresRest consejo = new ManejadorErroresRest();

    private ListAppender<ILoggingEvent> captura;
    private Logger loggerConsejo;
    private boolean aditivoOriginal;

    /** Captura lo que el consejo registra: así se asertan los eventos y no ensucian la consola. */
    @BeforeEach
    void capturarLog() {
        loggerConsejo = (Logger) LoggerFactory.getLogger(ManejadorErroresRest.class);
        aditivoOriginal = loggerConsejo.isAdditive();
        loggerConsejo.setAdditive(false);
        captura = new ListAppender<>();
        captura.start();
        loggerConsejo.addAppender(captura);
    }

    @AfterEach
    void soltarCaptura() {
        loggerConsejo.detachAppender(captura);
        loggerConsejo.setAdditive(aditivoOriginal);
        captura.stop();
    }

    /** Petición stub: al consejo solo le interesa la ruta para el campo instance. */
    private HttpServletRequest peticion(String ruta) {
        return (HttpServletRequest) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{HttpServletRequest.class},
                (objeto, metodo, args) -> switch (metodo.getName()) {
                    case "getRequestURI" -> ruta;
                    default -> throw new UnsupportedOperationException(metodo.getName());
                });
    }

    @Test
    void conflictoDeVersionEs409ConFormaDeProblema() {
        var respuesta = consejo.conflictoVersion(
                new ConflictoVersionException("p-1", 2L, 3L), peticion("/pedidos/p-1/estado"));
        assertThat(respuesta.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(respuesta.getHeaders().getContentType().toString()).isEqualTo("application/problem+json");
        Problema problema = respuesta.getBody();
        assertThat(problema.type()).endsWith("/errors/version-conflicto");
        assertThat(problema.status()).isEqualTo(409);
        assertThat(problema.instance()).isEqualTo("/pedidos/p-1/estado");
        // Un rechazo esperado del contrato se responde sin ensuciar el registro.
        assertThat(captura.list).isEmpty();
    }

    @Test
    void colisionDeIdempotenciaEs409() {
        var respuesta = consejo.conflictoIdempotencia(
                new ConflictoIdempotenciaException("clave-1"), peticion("/pedidos"));
        assertThat(respuesta.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(respuesta.getBody().type()).endsWith("/errors/idempotencia-conflicto");
        assertThat(captura.list).isEmpty();
    }

    @Test
    void transicionInvalidaEs422ConDetalleLegible() {
        var respuesta = consejo.transicionInvalida(
                new TransicionInvalidaException(EstadoPedido.ENTREGADO, EstadoPedido.EN_PREPARACION),
                peticion("/pedidos/p-1/estado"));
        assertThat(respuesta.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(respuesta.getBody().detail())
                .isEqualTo("no se puede pasar de ENTREGADO a EN_PREPARACION.");
        assertThat(respuesta.getBody().type()).endsWith("/errors/estado-invalido");
        assertThat(captura.list).isEmpty();
    }

    @Test
    void pedidoInexistenteEs404() {
        var respuesta = consejo.pedidoInexistente(
                new PedidoInexistenteException("p-9"), peticion("/pedidos/p-9"));
        assertThat(respuesta.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(respuesta.getBody().type()).endsWith("/errors/pedido-inexistente");
        assertThat(captura.list).isEmpty();
    }

    @Test
    void reglaDeDominioVioladaEs400() {
        var respuesta = consejo.entradaInvalida(
                new IllegalArgumentException("el pedido necesita al menos una línea"), peticion("/pedidos"));
        assertThat(respuesta.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(respuesta.getBody().errores()).isNull();
        assertThat(captura.list).isEmpty();
    }

    @Test
    void loInesperadoEs500SinFiltrarElDetalle() {
        var respuesta = consejo.inesperado(
                new IllegalStateException("detalles internos"), peticion("/pedidos/p-1"));
        assertThat(respuesta.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(respuesta.getBody().detail()).isEqualTo("El servicio no pudo completar la operación");
        assertThat(respuesta.getBody().type()).endsWith("/errors/error-interno");
        // El detalle del incidente va al registro del servidor, nunca al cuerpo de la respuesta.
        assertThat(captura.list).singleElement().satisfies(evento -> {
            assertThat(evento.getLevel()).isEqualTo(Level.ERROR);
            assertThat(evento.getFormattedMessage()).contains("/pedidos/p-1");
            assertThat(evento.getThrowableProxy()).isNotNull();
        });
        assertThat(respuesta.getBody().detail()).doesNotContain("detalles internos");
    }
}
