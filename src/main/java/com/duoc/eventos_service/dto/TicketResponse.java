package com.duoc.eventos_service.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** checksumSha256Base64 es el mismo SHA-256 en el formato que muestra la consola de S3. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TicketResponse(Long id, String numero, String codigo, Long compraId, Long eventoId, String evento,
                             String usuario, String nombreAsistente, String correoAsistente, Integer cantidad,
                             BigDecimal precioUnitario, BigDecimal precioTotal, String estado, Integer version,
                             String s3Key, String rutaEfs, String checksumSha256,
                             String checksumSha256Base64, Long tamanoBytes,
                             LocalDateTime fechaCreacion, LocalDateTime fechaModificacion,
                             LocalDateTime fechaSubida, LocalDateTime fechaEliminacion, String aviso,
                             MensajeEnviado mensaje) {

    /** Misma respuesta con el resultado de enviar los datos del ticket a RabbitMQ. */
    public TicketResponse conMensaje(MensajeEnviado enviado) {
        return new TicketResponse(id, numero, codigo, compraId, eventoId, evento, usuario, nombreAsistente,
                correoAsistente, cantidad, precioUnitario, precioTotal, estado, version, s3Key, rutaEfs,
                checksumSha256, checksumSha256Base64, tamanoBytes, fechaCreacion, fechaModificacion, fechaSubida,
                fechaEliminacion, aviso, enviado);
    }
}
