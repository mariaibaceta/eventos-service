package com.duoc.eventos_service.mensajeria;

import com.duoc.eventos_service.config.ColasProperties;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageBuilderSupport;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Publica en la cola 1 o en la cola 2 y espera la confirmación del broker (publisher confirms y returns). */
@Component
public class Publicador {

    static final String CABECERA_ORIGEN = "x-origen";
    static final String CABECERA_MOTIVO = "x-motivo";
    private static final long ESPERA_SEGUNDOS = 5;

    /** Dónde falló un mensaje de la cola 2. */
    enum Origen { OPERACION, PUBLICACION, CONSUMO }

    private final RabbitTemplate rabbit;
    private final ColasProperties colas;

    public Publicador(RabbitTemplate rabbit, ColasProperties colas) {
        this.rabbit = rabbit;
        this.colas = colas;
    }

    void enCola1(String mensajeId, byte[] json) {
        enviar(colas.exchange(), colas.cola1(), mensaje(mensajeId, json).build());
    }

    /** Pasa por el Dead Letter Exchange, la misma ruta que sigue un mensaje rechazado. */
    void enCola2(String mensajeId, byte[] contenido, Origen origen, String motivo) {
        enviar(colas.exchangeErrores(), colas.cola2(), mensaje(mensajeId, contenido)
                .setHeader(CABECERA_ORIGEN, origen.name())
                .setHeader(CABECERA_MOTIVO, motivo)
                .build());
    }

    private static MessageBuilderSupport<Message> mensaje(String mensajeId, byte[] contenido) {
        return MessageBuilder.withBody(contenido)
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .setContentEncoding(StandardCharsets.UTF_8.name())
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(mensajeId);
    }

    /** Lanza AmqpException si el broker rechaza el mensaje, no tiene una cola donde dejarlo o no confirma a tiempo. */
    private void enviar(String exchange, String cola, Message mensaje) {
        CorrelationData envio = new CorrelationData(UUID.randomUUID().toString());
        rabbit.send(exchange, cola, mensaje, envio);
        try {
            CorrelationData.Confirm confirmacion = envio.getFuture().get(ESPERA_SEGUNDOS, TimeUnit.SECONDS);
            if (!confirmacion.ack()) {
                throw new AmqpException("RabbitMQ rechazó el mensaje para la cola " + cola);
            }
            if (envio.getReturned() != null) {
                throw new AmqpException("RabbitMQ no pudo enrutar el mensaje a la cola " + cola);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AmqpException("Se interrumpió la espera de la confirmación de RabbitMQ", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new AmqpException("RabbitMQ no confirmó el mensaje para la cola " + cola, e);
        }
    }
}
