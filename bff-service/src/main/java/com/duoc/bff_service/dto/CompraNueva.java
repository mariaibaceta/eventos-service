package com.duoc.bff_service.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Solicitud de compra. El usuario no se recibe aquí: sale del token. */
public record CompraNueva(
        @NotNull(message = "El eventoId es obligatorio")
        Long eventoId,
        @NotNull(message = "La cantidad es obligatoria")
        @Min(value = 1, message = "La cantidad debe ser al menos 1")
        @Max(value = 20, message = "Se pueden reservar hasta 20 entradas por compra")
        Integer cantidad,
        @NotBlank(message = "El nombre del asistente es obligatorio")
        @Size(max = 80, message = "El nombre del asistente admite hasta 80 caracteres")
        String nombreAsistente,
        @NotBlank(message = "El correo del asistente es obligatorio")
        @Email(message = "El correo del asistente no es válido")
        @Size(max = 120, message = "El correo admite hasta 120 caracteres")
        String correoAsistente) {
}
