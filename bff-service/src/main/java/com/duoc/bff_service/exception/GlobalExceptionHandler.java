package com.duoc.bff_service.exception;

import com.duoc.bff_service.dto.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.OffsetDateTime;
import java.util.List;

/** Mismo formato JSON de errores que eventos-service, para que el frontend los trate igual. */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ServicioException.class)
    ResponseEntity<ErrorResponse> servicio(ServicioException ex, HttpServletRequest req) {
        HttpStatus status = HttpStatus.resolve(ex.status().value());
        return respuesta(status == null ? HttpStatus.BAD_GATEWAY : status, ex.getMessage(), req, ex.detalles());
    }

    @ExceptionHandler(ServicioNoDisponibleException.class)
    ResponseEntity<ErrorResponse> noDisponible(ServicioNoDisponibleException ex, HttpServletRequest req) {
        LOG.error("Sin conexión con eventos-service", ex);
        return respuesta(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage(), req, List.of());
    }

    @ExceptionHandler(SinRespuestaException.class)
    ResponseEntity<ErrorResponse> sinRespuesta(SinRespuestaException ex, HttpServletRequest req) {
        LOG.error("eventos-service no respondió", ex);
        return respuesta(HttpStatus.GATEWAY_TIMEOUT, ex.getMessage(), req, List.of());
    }

    @ExceptionHandler(AmqpException.class)
    ResponseEntity<ErrorResponse> colas(AmqpException ex, HttpServletRequest req) {
        LOG.error("Error de RabbitMQ en {} {}", req.getMethod(), req.getRequestURI(), ex);
        return respuesta(HttpStatus.SERVICE_UNAVAILABLE, "RabbitMQ no está disponible. Intente nuevamente", req,
                List.of());
    }

    @ExceptionHandler(ConflictoException.class)
    ResponseEntity<ErrorResponse> conflicto(ConflictoException ex, HttpServletRequest req) {
        return respuesta(HttpStatus.CONFLICT, ex.getMessage(), req, List.of());
    }

    @ExceptionHandler(PermisoDenegadoException.class)
    ResponseEntity<ErrorResponse> permisoDenegado(PermisoDenegadoException ex, HttpServletRequest req) {
        return respuesta(HttpStatus.FORBIDDEN, ex.getMessage(), req, List.of());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorResponse> validacion(MethodArgumentNotValidException ex, HttpServletRequest req) {
        List<String> detalles = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> e.getField() + ": " + e.getDefaultMessage()).sorted().toList();
        return respuesta(HttpStatus.BAD_REQUEST, "Datos de entrada inválidos", req, detalles);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<ErrorResponse> parametros(HandlerMethodValidationException ex, HttpServletRequest req) {
        List<String> detalles = ex.getAllErrors().stream().map(e -> e.getDefaultMessage()).sorted().toList();
        return respuesta(HttpStatus.BAD_REQUEST, "Parámetros inválidos", req, detalles);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorResponse> cuerpoIlegible(HttpMessageNotReadableException ex, HttpServletRequest req) {
        return respuesta(HttpStatus.BAD_REQUEST,
                "El cuerpo de la solicitud no es un JSON válido o tiene un tipo de dato incorrecto", req, List.of());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ErrorResponse> tipoIncorrecto(MethodArgumentTypeMismatchException ex, HttpServletRequest req) {
        return respuesta(HttpStatus.BAD_REQUEST, "Valor inválido para el parámetro '" + ex.getName() + "'", req,
                List.of());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ErrorResponse> rutaInexistente(NoResourceFoundException ex, HttpServletRequest req) {
        return respuesta(HttpStatus.NOT_FOUND, "La ruta solicitada no existe", req, List.of());
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ErrorResponse> metodo(HttpRequestMethodNotSupportedException ex, HttpServletRequest req) {
        return respuesta(HttpStatus.METHOD_NOT_ALLOWED, "Método HTTP no permitido en esta ruta", req, List.of());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> inesperado(Exception ex, HttpServletRequest req) {
        LOG.error("Error no controlado en {} {}", req.getMethod(), req.getRequestURI(), ex);
        return respuesta(HttpStatus.INTERNAL_SERVER_ERROR, "Error interno del servidor", req, List.of());
    }

    private static ResponseEntity<ErrorResponse> respuesta(HttpStatus status, String mensaje, HttpServletRequest req,
                                                           List<String> detalles) {
        return ResponseEntity.status(status).body(new ErrorResponse(OffsetDateTime.now(), status.value(),
                status.getReasonPhrase(), mensaje, req.getRequestURI(), detalles));
    }
}
