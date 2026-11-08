package com.liverpool.pedidos.pedido.adapter.in.rest;

import com.liverpool.pedidos.pedido.application.ConflictoIdempotenciaException;
import com.liverpool.pedidos.pedido.application.ConflictoVersionException;
import com.liverpool.pedidos.pedido.application.PedidoInexistenteException;
import com.liverpool.pedidos.pedido.domain.TransicionInvalidaException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;

/**
 * Todo error del borde se responde como application/problem+json con la forma del
 * contrato (openapi.yaml, schema Problema). La correspondencia excepción→estado es
 * la que fija el contrato: conflicto de versión o de clave 409, transición no
 * autorizada 422, pedido inexistente 404, entrada inválida 400 con detalle por
 * campo. El resto es 500 sin filtrar el detalle al cliente: se registra aquí, que
 * es donde se sabe la petición real.
 */
@RestControllerAdvice
public class ManejadorErroresRest {

    private static final Logger log = LoggerFactory.getLogger(ManejadorErroresRest.class);
    private static final MediaType PROBLEMA = MediaType.valueOf("application/problem+json");

    @ExceptionHandler(ConflictoVersionException.class)
    public ResponseEntity<Problema> conflictoVersion(ConflictoVersionException e, HttpServletRequest peticion) {
        return problema(Problema.de("version-conflicto", "Conflicto de versión",
                HttpStatus.CONFLICT.value(), e.getMessage(), ruta(peticion)), HttpStatus.CONFLICT);
    }

    @ExceptionHandler(ConflictoIdempotenciaException.class)
    public ResponseEntity<Problema> conflictoIdempotencia(ConflictoIdempotenciaException e, HttpServletRequest peticion) {
        return problema(Problema.de("idempotencia-conflicto", "Colisión de Idempotency-Key",
                HttpStatus.CONFLICT.value(), e.getMessage(), ruta(peticion)), HttpStatus.CONFLICT);
    }

    @ExceptionHandler(TransicionInvalidaException.class)
    public ResponseEntity<Problema> transicionInvalida(TransicionInvalidaException e, HttpServletRequest peticion) {
        return problema(Problema.de("estado-invalido", "Transición de estado no autorizada",
                HttpStatus.UNPROCESSABLE_ENTITY.value(), e.getMessage() + ".", ruta(peticion)),
                HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @ExceptionHandler(PedidoInexistenteException.class)
    public ResponseEntity<Problema> pedidoInexistente(PedidoInexistenteException e, HttpServletRequest peticion) {
        return problema(Problema.de("pedido-inexistente", "Pedido no encontrado",
                HttpStatus.NOT_FOUND.value(), e.getMessage(), ruta(peticion)), HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Problema> cuerpoInvalido(MethodArgumentNotValidException e, HttpServletRequest peticion) {
        List<Problema.CampoError> errores = e.getBindingResult().getFieldErrors().stream()
                .map(this::campoError)
                .toList();
        Problema problema = Problema.validacion("Uno o más campos no cumplen el contrato",
                ruta(peticion), errores);
        return problema(problema, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Problema> parametroInvalido(ConstraintViolationException e, HttpServletRequest peticion) {
        List<Problema.CampoError> errores = e.getConstraintViolations().stream()
                .map(v -> new Problema.CampoError(v.getPropertyPath().toString(), v.getMessage()))
                .toList();
        return problema(Problema.validacion("Uno o más parámetros no cumplen el contrato",
                ruta(peticion), errores), HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler({MissingRequestHeaderException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class,
            IllegalArgumentException.class})
    public ResponseEntity<Problema> entradaInvalida(Exception e, HttpServletRequest peticion) {
        return problema(Problema.de("validacion", "La solicitud no pasa la validación de entrada",
                HttpStatus.BAD_REQUEST.value(), detalleDe(e), ruta(peticion)), HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Problema> inesperado(Exception e, HttpServletRequest peticion) {
        log.error("fallo inesperado en {}", peticion.getRequestURI(), e);
        return problema(Problema.de("error-interno", "Error interno",
                HttpStatus.INTERNAL_SERVER_ERROR.value(), "El servicio no pudo completar la operación",
                ruta(peticion)), HttpStatus.INTERNAL_SERVER_ERROR);
    }

    private ResponseEntity<Problema> problema(Problema problema, HttpStatus estado) {
        return ResponseEntity.status(estado).contentType(PROBLEMA).body(problema);
    }

    private Problema.CampoError campoError(FieldError error) {
        return new Problema.CampoError(error.getField(), error.getDefaultMessage());
    }

    private String detalleDe(Exception e) {
        return e.getMessage() == null ? "la entrada no cumple el contrato" : e.getMessage();
    }

    private String ruta(HttpServletRequest peticion) {
        return peticion.getRequestURI();
    }
}
