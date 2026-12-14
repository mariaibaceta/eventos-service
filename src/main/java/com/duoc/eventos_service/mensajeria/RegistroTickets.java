package com.duoc.eventos_service.mensajeria;

import com.duoc.eventos_service.dto.MensajeTicket;
import com.duoc.eventos_service.model.EstadoTicket;
import com.duoc.eventos_service.model.Ticket;
import com.duoc.eventos_service.model.TicketProcesado;
import com.duoc.eventos_service.model.TipoOperacion;
import com.duoc.eventos_service.repository.TicketProcesadoRepository;
import com.duoc.eventos_service.repository.TicketRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

/** Guarda en la tabla tickets_cola los mensajes de la cola 1. Cada mensaje usa su propia transacción. */
@Service
public class RegistroTickets {

    private final TicketProcesadoRepository procesados;
    private final TicketRepository tickets;
    private final Clock reloj;

    public RegistroTickets(TicketProcesadoRepository procesados, TicketRepository tickets, Clock reloj) {
        this.procesados = procesados;
        this.tickets = tickets;
        this.reloj = reloj;
    }

    /** Devuelve false si el mensaje ya estaba guardado (RabbitMQ lo reentregó). */
    @Transactional
    public boolean guardar(MensajeTicket m) {
        if (procesados.existsByMensajeId(m.id())) {
            return false;
        }
        validarVigente(m);

        TicketProcesado p = new TicketProcesado();
        p.setMensajeId(m.id());
        p.setOperacion(m.operacion());
        p.setTicketId(m.ticketId());
        p.setCompraId(m.compraId());
        p.setEventoId(m.eventoId());
        p.setEvento(m.evento());
        p.setUsuario(m.usuario());
        p.setCantidad(m.cantidad());
        p.setPrecioTotal(m.precioTotal());
        p.setEstado(m.estado());
        p.setVersion(m.version());
        p.setS3Key(m.s3Key());
        p.setChecksumSha256(m.checksumSha256());
        p.setFechaOperacion(m.fecha());
        p.setFechaProcesamiento(LocalDateTime.now(reloj).withNano(0));
        procesados.save(p);
        return true;
    }

    /** Un ticket eliminado mientras el mensaje esperaba en la cola ya no es válido; su eliminación sí se registra. */
    private void validarVigente(MensajeTicket m) {
        Ticket ticket = tickets.findById(m.ticketId())
                .orElseThrow(() -> new MensajeInvalidoException("No existe el ticket con id " + m.ticketId()));
        if (m.operacion() != TipoOperacion.ELIMINADO && ticket.getEstado() == EstadoTicket.ELIMINADO) {
            throw new MensajeInvalidoException("El ticket " + m.ticketId()
                    + " fue eliminado antes de procesar el mensaje " + m.operacion());
        }
    }
}
