package com.duoc.bff_service.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Datos del ticket que usa el frontend. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Ticket(Long id, String numero, Long compraId, Long eventoId, String evento, String usuario,
                     String nombreAsistente, Integer cantidad, BigDecimal precioUnitario, BigDecimal precioTotal,
                     String estado, String s3Key, LocalDateTime fechaCreacion) {
}
