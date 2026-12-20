package com.duoc.bff_service.mensajeria;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Contenido (JSON) de cada mensaje de la cola de solicitudes. Las validaciones se aplican al consumirlo. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MensajeCompra(@NotBlank String id, @NotNull LocalDateTime fecha, @NotBlank String usuario,
                            @NotNull Long eventoId, String evento, @NotNull Integer cantidad, BigDecimal precioTotal,
                            @NotBlank String nombreAsistente, @NotBlank String correoAsistente) {
}
