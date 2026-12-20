package com.duoc.bff_service.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Datos para agregar un evento. eventos-service los valida y el BFF entrega su respuesta. */
public record EventoNuevo(String nombre, LocalDateTime fecha, String lugar, BigDecimal precio, Integer capacidad) {
}
