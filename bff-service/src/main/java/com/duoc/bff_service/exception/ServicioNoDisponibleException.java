package com.duoc.bff_service.exception;

/** 503: no fue posible conectarse con eventos-service, por lo que la operación no llegó a ejecutarse. */
public class ServicioNoDisponibleException extends RuntimeException {
    public ServicioNoDisponibleException(Throwable cause) {
        super("eventos-service no está disponible. Intente nuevamente en unos minutos", cause);
    }
}
