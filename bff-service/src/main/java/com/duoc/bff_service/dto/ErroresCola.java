package com.duoc.bff_service.dto;

import java.util.List;

/** Mensajes de la cola de errores. Leerlos no los saca de la cola. */
public record ErroresCola(String cola, long total, List<MensajeConError> mensajes) {

    /** @param contenido JSON del mensaje, o el texto tal como llegó si no es un JSON válido */
    public record MensajeConError(String mensajeId, String motivo, Object contenido) {
    }
}
