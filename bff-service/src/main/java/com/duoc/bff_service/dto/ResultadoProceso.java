package com.duoc.bff_service.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Resultado de consumir la cola de solicitudes.
 *
 * @param aviso por qué se detuvo antes de terminar; no aparece si no hubo interrupción
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ResultadoProceso(int leidas, int completadas, int repetidas, int enviadasAErrores, long pendientes,
                               String aviso, List<Detalle> solicitudes) {

    public enum Resultado { COMPLETADA, REPETIDA, ENVIADA_A_ERRORES }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Detalle(String solicitudId, String usuario, Resultado resultado, Long compraId, Long ticketId,
                          String motivo) {
    }
}
