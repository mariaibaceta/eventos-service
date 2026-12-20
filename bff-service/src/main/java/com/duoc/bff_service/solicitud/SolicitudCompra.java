package com.duoc.bff_service.solicitud;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Fila de la tabla solicitudes_compra. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SolicitudCompra(String id, String usuario, Long eventoId, String evento, Integer cantidad,
                              BigDecimal precioUnitario, BigDecimal precioTotal, EstadoSolicitud estado,
                              Long compraId, Long ticketId, String motivo, LocalDateTime fechaSolicitud,
                              LocalDateTime fechaProceso) {
}
