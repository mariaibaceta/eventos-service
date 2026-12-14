package com.duoc.eventos_service.dto;

import java.util.List;

/** Mensajes de la cola 2. Leerlos no los saca de la cola. */
public record ErroresColaResponse(String cola, long total, List<MensajeConError> mensajes) {

    /**
     * @param origen    OPERACION (falló la operación del ticket), PUBLICACION (la cola 1 no lo recibió) o CONSUMO
     * @param contenido JSON del mensaje, o el texto tal como llegó si no es un JSON válido
     */
    public record MensajeConError(String mensajeId, String origen, String motivo, Object contenido) {
    }
}
