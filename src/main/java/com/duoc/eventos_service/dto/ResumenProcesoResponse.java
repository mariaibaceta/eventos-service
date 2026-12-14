package com.duoc.eventos_service.dto;

import com.duoc.eventos_service.model.TipoOperacion;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/** Resultado de consumir la cola 1: qué se guardó en la base de datos y qué pasó a la cola de errores. */
public record ResumenProcesoResponse(int leidos, int guardados, int repetidos, int enviadosAErrores,
                                     long pendientes, List<Detalle> mensajes) {

    public enum Resultado { GUARDADO, REPETIDO, ENVIADO_A_ERRORES }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Detalle(String mensajeId, TipoOperacion operacion, Long ticketId, Resultado resultado,
                          String motivo) {
    }
}
