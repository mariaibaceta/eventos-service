package com.duoc.bff_service.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Nombres de la topología de RabbitMQ.
 *
 * @param exchange        exchange que recibe las solicitudes de compra
 * @param solicitudes     cola principal: solicitudes pendientes de comprar
 * @param exchangeErrores Dead Letter Exchange de la cola de solicitudes
 * @param errores         cola de errores: solicitudes que no se pudieron completar
 */
@ConfigurationProperties("app.colas")
public record ColasProperties(String exchange, String solicitudes, String exchangeErrores, String errores) {
}
