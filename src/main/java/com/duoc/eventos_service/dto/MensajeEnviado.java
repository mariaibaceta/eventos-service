package com.duoc.eventos_service.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Resultado de enviar los datos del ticket a RabbitMQ.
 *
 * @param id     id del mensaje
 * @param cola   cola que lo recibió; no aparece si RabbitMQ no estaba disponible
 * @param motivo por qué no llegó a la cola 1; no aparece si llegó
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MensajeEnviado(String id, String cola, String motivo) {
}
