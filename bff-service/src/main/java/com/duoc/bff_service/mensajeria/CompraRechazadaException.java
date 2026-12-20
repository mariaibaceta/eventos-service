package com.duoc.bff_service.mensajeria;

/** La solicitud no se puede completar; el motivo viaja con el mensaje a la cola de errores. */
public class CompraRechazadaException extends RuntimeException {
    public CompraRechazadaException(String message) {
        super(message);
    }
}
