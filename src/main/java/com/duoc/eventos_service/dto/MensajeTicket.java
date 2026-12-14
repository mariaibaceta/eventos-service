package com.duoc.eventos_service.dto;

import com.duoc.eventos_service.model.TipoOperacion;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Contenido (JSON) de los mensajes. Las validaciones se aplican al consumir la cola 1. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MensajeTicket(@NotBlank String id, @NotNull TipoOperacion operacion, @NotNull LocalDateTime fecha,
                            @NotNull Long ticketId, @NotNull Long compraId, @NotNull Long eventoId,
                            @NotBlank String evento, @NotBlank String usuario, @NotNull Integer cantidad,
                            @NotNull BigDecimal precioTotal, @NotBlank String estado, @NotNull Integer version,
                            String s3Key, String checksumSha256) {

    public static MensajeTicket de(String id, TipoOperacion operacion, LocalDateTime fecha, TicketResponse t) {
        return new MensajeTicket(id, operacion, fecha, t.id(), t.compraId(), t.eventoId(), t.evento(), t.usuario(),
                t.cantidad(), t.precioTotal(), t.estado(), t.version(), t.s3Key(), t.checksumSha256());
    }

    /** Operación que no terminó: solo se conoce sobre qué ticket o compra se pidió. */
    public static MensajeTicket fallido(String id, TipoOperacion operacion, LocalDateTime fecha, Long ticketId,
                                        Long compraId) {
        return new MensajeTicket(id, operacion, fecha, ticketId, compraId, null, null, null, null, null, null, null,
                null, null);
    }
}
