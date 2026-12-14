package com.duoc.eventos_service.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Topología de RabbitMQ: exchange de tickets → cola 1 → (si un mensaje se rechaza) Dead Letter Exchange → cola 2.
 * Spring la declara en el broker al abrir la primera conexión. Cada cola usa su nombre como routing key.
 */
@Configuration
@EnableConfigurationProperties(ColasProperties.class)
public class ColasConfig {

    @Bean
    DirectExchange exchangeTickets(ColasProperties colas) {
        return new DirectExchange(colas.exchange());
    }

    @Bean
    DirectExchange exchangeErrores(ColasProperties colas) {
        return new DirectExchange(colas.exchangeErrores());
    }

    @Bean
    Queue cola1(ColasProperties colas) {
        return QueueBuilder.durable(colas.cola1())
                .deadLetterExchange(colas.exchangeErrores())
                .deadLetterRoutingKey(colas.cola2())
                .build();
    }

    @Bean
    Queue cola2(ColasProperties colas) {
        return QueueBuilder.durable(colas.cola2()).build();
    }

    @Bean
    Binding enlaceCola1(Queue cola1, DirectExchange exchangeTickets) {
        return BindingBuilder.bind(cola1).to(exchangeTickets).with(cola1.getName());
    }

    @Bean
    Binding enlaceCola2(Queue cola2, DirectExchange exchangeErrores) {
        return BindingBuilder.bind(cola2).to(exchangeErrores).with(cola2.getName());
    }
}
