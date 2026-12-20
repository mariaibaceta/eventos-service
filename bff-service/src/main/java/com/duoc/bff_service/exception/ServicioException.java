package com.duoc.bff_service.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

import java.util.List;

/** eventos-service respondió con un error. Se conserva su código y su mensaje para entregarlos al frontend. */
public class ServicioException extends RuntimeException {

    private final HttpStatusCode status;
    private final List<String> detalles;

    public ServicioException(HttpStatusCode status, String message, List<String> detalles) {
        super(message);
        this.status = status;
        this.detalles = detalles == null ? List.of() : detalles;
    }

    public HttpStatusCode status() {
        return status;
    }

    public List<String> detalles() {
        return detalles;
    }

    /** El rechazo es por el token de quien procesa la cola, no por el contenido del mensaje. */
    public boolean esPorElToken() {
        return status.isSameCodeAs(HttpStatus.UNAUTHORIZED) || status.isSameCodeAs(HttpStatus.FORBIDDEN);
    }
}
