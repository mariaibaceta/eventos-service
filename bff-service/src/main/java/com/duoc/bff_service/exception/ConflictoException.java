package com.duoc.bff_service.exception;

/** 409: la solicitud choca con el estado actual, por ejemplo, no quedan entradas suficientes. */
public class ConflictoException extends RuntimeException {
    public ConflictoException(String message) {
        super(message);
    }
}
