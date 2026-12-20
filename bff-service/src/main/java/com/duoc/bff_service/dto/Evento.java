package com.duoc.bff_service.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record Evento(Long id, String nombre, LocalDateTime fecha, String lugar, BigDecimal precio,
                     Integer capacidad, long entradasDisponibles) {
}
