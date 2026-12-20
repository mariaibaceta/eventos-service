package com.duoc.bff_service.dto;

import com.duoc.bff_service.solicitud.EstadoSolicitud;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Respuesta 202: la solicitud quedó en la cola, con el resumen de lo que se va a comprar. */
public record CompraAceptada(String solicitudId, EstadoSolicitud estado, String cola, Resumen resumen) {

    public record Resumen(Long eventoId, String evento, LocalDateTime fecha, String lugar, Integer cantidad,
                          BigDecimal precioUnitario, BigDecimal precioTotal) {
    }
}
