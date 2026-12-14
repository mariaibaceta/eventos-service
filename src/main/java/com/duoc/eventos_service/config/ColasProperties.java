package com.duoc.eventos_service.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Nombres de la topología de RabbitMQ.
 *
 * @param exchange        exchange que recibe los datos de cada operación de ticket
 * @param cola1           cola principal: mensajes pendientes de guardar en la base de datos
 * @param exchangeErrores Dead Letter Exchange de la cola 1
 * @param cola2           cola de errores: guarda todos los mensajes que fallaron
 */
@ConfigurationProperties("app.colas")
public record ColasProperties(String exchange, String cola1, String exchangeErrores, String cola2) {
}
