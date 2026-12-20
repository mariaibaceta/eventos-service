package com.duoc.bff_service.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Topología de RabbitMQ: exchange compras → cola de solicitudes → (si un mensaje se rechaza) Dead Letter Exchange
 * → cola de errores. Spring la declara en el broker al abrir la primera conexión.
 */
@Configuration
@EnableConfigurationProperties(ColasProperties.class)
public class ColasConfig {

    @Bean
    DirectExchange exchangeCompras(ColasProperties colas) {
        return new DirectExchange(colas.exchange());
    }

    @Bean
    DirectExchange exchangeErrores(ColasProperties colas) {
        return new DirectExchange(colas.exchangeErrores());
    }

    @Bean
    Queue colaSolicitudes(ColasProperties colas) {
        return QueueBuilder.durable(colas.solicitudes())
                .deadLetterExchange(colas.exchangeErrores())
                .deadLetterRoutingKey(colas.errores())
                .build();
    }

    @Bean
    Queue colaErrores(ColasProperties colas) {
        return QueueBuilder.durable(colas.errores()).build();
    }

    @Bean
    Binding enlaceSolicitudes(Queue colaSolicitudes, DirectExchange exchangeCompras) {
        return BindingBuilder.bind(colaSolicitudes).to(exchangeCompras).with(colaSolicitudes.getName());
    }

    @Bean
    Binding enlaceErrores(Queue colaErrores, DirectExchange exchangeErrores) {
        return BindingBuilder.bind(colaErrores).to(exchangeErrores).with(colaErrores.getName());
    }
}
