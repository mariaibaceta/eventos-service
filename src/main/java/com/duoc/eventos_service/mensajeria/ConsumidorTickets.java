package com.duoc.eventos_service.mensajeria;

import com.duoc.eventos_service.config.ColasProperties;
import com.duoc.eventos_service.dto.ErroresColaResponse;
import com.duoc.eventos_service.dto.ErroresColaResponse.MensajeConError;
import com.duoc.eventos_service.dto.MensajeTicket;
import com.duoc.eventos_service.dto.ResumenProcesoResponse;
import com.duoc.eventos_service.dto.ResumenProcesoResponse.Detalle;
import com.duoc.eventos_service.dto.ResumenProcesoResponse.Resultado;
import com.duoc.eventos_service.mensajeria.Publicador.Origen;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.GetResponse;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Consumidor bajo demanda: lee la cola 1 cuando se llama al endpoint y guarda cada mensaje en la base de datos.
 * Un mensaje sale de la cola 1 solo cuando quedó guardado o cuando la cola 2 confirmó que lo recibió.
 */
@Service
public class ConsumidorTickets {

    private static final Logger LOG = LoggerFactory.getLogger(ConsumidorTickets.class);

    private final RabbitTemplate rabbit;
    private final Publicador publicador;
    private final RegistroTickets registro;
    private final ColasProperties colas;
    private final JsonMapper json;
    private final Validator validador;

    public ConsumidorTickets(RabbitTemplate rabbit, Publicador publicador, RegistroTickets registro,
                             ColasProperties colas, JsonMapper json, Validator validador) {
        this.rabbit = rabbit;
        this.publicador = publicador;
        this.registro = registro;
        this.colas = colas;
        this.json = json;
        this.validador = validador;
    }

    /** Procesa hasta 'maximo' mensajes pendientes de la cola 1. */
    public ResumenProcesoResponse procesar(int maximo) {
        return rabbit.execute(canal -> {
            List<Detalle> detalles = new ArrayList<>();
            GetResponse entrega;
            while (detalles.size() < maximo && (entrega = canal.basicGet(colas.cola1(), false)) != null) {
                detalles.add(procesar(canal, entrega));
            }
            return new ResumenProcesoResponse(detalles.size(), contar(detalles, Resultado.GUARDADO),
                    contar(detalles, Resultado.REPETIDO), contar(detalles, Resultado.ENVIADO_A_ERRORES),
                    canal.messageCount(colas.cola1()), detalles);
        });
    }

    private Detalle procesar(Channel canal, GetResponse entrega) throws IOException {
        long etiqueta = entrega.getEnvelope().getDeliveryTag();
        String mensajeId = entrega.getProps().getMessageId();
        MensajeTicket mensaje = null;
        Resultado resultado = Resultado.ENVIADO_A_ERRORES;
        String motivo = null;
        try {
            mensaje = leer(entrega.getBody());
            resultado = registro.guardar(mensaje) ? Resultado.GUARDADO : Resultado.REPETIDO;
        } catch (MensajeInvalidoException e) {
            motivo = e.getMessage();
        } catch (RuntimeException e) {
            LOG.error("No se pudo guardar el mensaje {}", mensajeId, e);
            motivo = "Error al guardar el mensaje en la base de datos";
        }
        if (motivo == null) {
            canal.basicAck(etiqueta, false);
        } else {
            rechazar(canal, etiqueta, mensajeId, entrega.getBody(), motivo);
        }
        return new Detalle(mensajeId, mensaje == null ? null : mensaje.operacion(),
                mensaje == null ? null : mensaje.ticketId(), resultado, motivo);
    }

    private MensajeTicket leer(byte[] contenido) {
        MensajeTicket mensaje;
        try {
            mensaje = json.readValue(contenido, MensajeTicket.class);
        } catch (JacksonException e) {
            throw new MensajeInvalidoException("El contenido no es un mensaje de ticket válido");
        }
        if (mensaje == null) {
            throw new MensajeInvalidoException("El mensaje está vacío");
        }
        String faltantes = validador.validate(mensaje).stream().map(v -> v.getPropertyPath().toString()).sorted()
                .collect(Collectors.joining(", "));
        if (!faltantes.isEmpty()) {
            throw new MensajeInvalidoException("Faltan datos obligatorios: " + faltantes);
        }
        return mensaje;
    }

    /**
     * Envía el mensaje a la cola 2 con su motivo y lo saca de la cola 1. Si esa publicación falla, lo rechaza sin
     * reencolar: RabbitMQ lo pasa igual a la cola 2 por el Dead Letter Exchange, aunque sin el motivo.
     */
    private void rechazar(Channel canal, long etiqueta, String mensajeId, byte[] contenido, String motivo)
            throws IOException {
        LOG.warn("Mensaje {} a la cola {}: {}", mensajeId, colas.cola2(), motivo);
        try {
            publicador.enCola2(mensajeId, contenido, Origen.CONSUMO, motivo);
            canal.basicAck(etiqueta, false);
        } catch (AmqpException e) {
            LOG.warn("No se pudo publicar en {}; el mensaje {} pasa por el Dead Letter Exchange", colas.cola2(),
                    mensajeId, e);
            canal.basicReject(etiqueta, false);
        }
    }

    /** Muestra hasta 'maximo' mensajes de la cola 2 y los devuelve a la cola en la misma posición. */
    public ErroresColaResponse errores(int maximo) {
        return rabbit.execute(canal -> {
            long total = canal.messageCount(colas.cola2());
            List<MensajeConError> mensajes = new ArrayList<>();
            long ultima = 0;
            try {
                GetResponse entrega;
                while (mensajes.size() < maximo && (entrega = canal.basicGet(colas.cola2(), false)) != null) {
                    ultima = entrega.getEnvelope().getDeliveryTag();
                    mensajes.add(conError(entrega));
                }
            } finally {
                if (ultima > 0) {
                    canal.basicNack(ultima, true, true);
                }
            }
            return new ErroresColaResponse(colas.cola2(), total, mensajes);
        });
    }

    private MensajeConError conError(GetResponse entrega) {
        Map<String, Object> cabeceras = entrega.getProps().getHeaders() == null ? Map.of()
                : entrega.getProps().getHeaders();
        // Sin cabeceras propias, llegó directo desde la cola 1 por el Dead Letter Exchange
        Object origen = cabeceras.getOrDefault(Publicador.CABECERA_ORIGEN, Origen.CONSUMO);
        Object motivo = cabeceras.getOrDefault(Publicador.CABECERA_MOTIVO, "Rechazado en la cola " + colas.cola1());
        Object contenido;
        try {
            contenido = json.readValue(entrega.getBody(), Object.class);
        } catch (JacksonException e) {
            contenido = new String(entrega.getBody(), StandardCharsets.UTF_8);
        }
        return new MensajeConError(entrega.getProps().getMessageId(), origen.toString(), motivo.toString(),
                contenido);
    }

    private static int contar(List<Detalle> detalles, Resultado resultado) {
        return (int) detalles.stream().filter(d -> d.resultado() == resultado).count();
    }
}
