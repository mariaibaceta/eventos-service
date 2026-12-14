package com.duoc.eventos_service.mensajeria;

import com.duoc.eventos_service.config.ColasProperties;
import com.duoc.eventos_service.dto.MensajeEnviado;
import com.duoc.eventos_service.dto.MensajeTicket;
import com.duoc.eventos_service.dto.TicketResponse;
import com.duoc.eventos_service.exception.AlmacenamientoException;
import com.duoc.eventos_service.exception.IntegridadArchivoException;
import com.duoc.eventos_service.exception.S3AccesoDenegadoException;
import com.duoc.eventos_service.mensajeria.Publicador.Origen;
import com.duoc.eventos_service.model.EstadoTicket;
import com.duoc.eventos_service.model.TipoOperacion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Productor: envía a la cola 1 los datos de cada operación de ticket y a la cola 2 los que fallan.
 * Publica después de que la operación terminó (con su transacción ya confirmada), para no anunciar cambios que
 * se revirtieron. Si RabbitMQ no está disponible, la operación no se pierde: la respuesta y el log lo informan.
 */
@Service
public class ProductorTickets {

    private static final Logger LOG = LoggerFactory.getLogger(ProductorTickets.class);

    private final Publicador publicador;
    private final ColasProperties colas;
    private final JsonMapper json;
    private final Clock reloj;

    public ProductorTickets(Publicador publicador, ColasProperties colas, JsonMapper json, Clock reloj) {
        this.publicador = publicador;
        this.colas = colas;
        this.json = json;
        this.reloj = reloj;
    }

    /**
     * Ejecuta la operación y publica su resultado.
     *
     * @param ticketId ticket sobre el que se opera (null al generar)
     * @param compraId compra de la que se genera el ticket (null en las demás operaciones)
     */
    public TicketResponse ejecutar(TipoOperacion operacion, Long ticketId, Long compraId,
                                   Supplier<TicketResponse> accion) {
        String id = UUID.randomUUID().toString();
        TicketResponse ticket;
        try {
            ticket = accion.get();
        } catch (AlmacenamientoException | IntegridadArchivoException | S3AccesoDenegadoException e) {
            enviarACola2(MensajeTicket.fallido(id, operacion, ahora(), ticketId, compraId), Origen.OPERACION,
                    e.getMessage());
            throw e;
        }
        MensajeTicket mensaje = MensajeTicket.de(id, operacion, ahora(), ticket);
        // El ticket existe, pero su PDF no llegó a S3: la operación quedó incompleta
        if (EstadoTicket.GENERADO.name().equals(ticket.estado())) {
            return ticket.conMensaje(enviarACola2(mensaje, Origen.OPERACION, ticket.aviso()));
        }
        return ticket.conMensaje(enviarACola1(mensaje));
    }

    private MensajeEnviado enviarACola1(MensajeTicket mensaje) {
        try {
            publicador.enCola1(mensaje.id(), json.writeValueAsBytes(mensaje));
            LOG.info("Mensaje {} ({} ticket {}) en la cola {}", mensaje.id(), mensaje.operacion(),
                    mensaje.ticketId(), colas.cola1());
            return new MensajeEnviado(mensaje.id(), colas.cola1(), null);
        } catch (AmqpException e) {
            LOG.warn("El mensaje {} no llegó a la cola {}: {}", mensaje.id(), colas.cola1(), e.getMessage());
            return enviarACola2(mensaje, Origen.PUBLICACION, e.getMessage());
        }
    }

    private MensajeEnviado enviarACola2(MensajeTicket mensaje, Origen origen, String motivo) {
        byte[] contenido = json.writeValueAsBytes(mensaje);
        try {
            publicador.enCola2(mensaje.id(), contenido, origen, motivo);
            LOG.warn("Mensaje {} ({} ticket {}) en la cola {}: {}", mensaje.id(), mensaje.operacion(),
                    mensaje.ticketId(), colas.cola2(), motivo);
            return new MensajeEnviado(mensaje.id(), colas.cola2(), motivo);
        } catch (AmqpException e) {
            LOG.error("RabbitMQ no disponible. Mensaje sin enviar: {}", json.writeValueAsString(mensaje), e);
            return new MensajeEnviado(mensaje.id(), null,
                    "RabbitMQ no está disponible: los datos del ticket no se enviaron a ninguna cola");
        }
    }

    private LocalDateTime ahora() {
        return LocalDateTime.now(reloj).withNano(0);
    }
}
