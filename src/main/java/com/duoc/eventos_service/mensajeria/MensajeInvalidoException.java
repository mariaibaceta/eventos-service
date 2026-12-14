package com.duoc.eventos_service.mensajeria;

/** El mensaje de la cola 1 no se puede guardar; el motivo viaja con él a la cola 2. */
class MensajeInvalidoException extends RuntimeException {
    MensajeInvalidoException(String message) {
        super(message);
    }
}
