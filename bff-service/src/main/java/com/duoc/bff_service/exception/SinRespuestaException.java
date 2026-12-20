package com.duoc.bff_service.exception;

/** 504: la llamada salió hacia eventos-service, pero no se recibió la respuesta. No se sabe si se ejecutó. */
public class SinRespuestaException extends RuntimeException {
    public SinRespuestaException(Throwable cause) {
        super("eventos-service no respondió a tiempo", cause);
    }
}
