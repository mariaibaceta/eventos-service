package com.duoc.bff_service.servicio;

import com.duoc.bff_service.cliente.EventosCliente;
import com.duoc.bff_service.config.ColasProperties;
import com.duoc.bff_service.dto.CompraAceptada;
import com.duoc.bff_service.dto.CompraNueva;
import com.duoc.bff_service.dto.Evento;
import com.duoc.bff_service.dto.ResultadoProceso.Detalle;
import com.duoc.bff_service.dto.ResultadoProceso.Resultado;
import com.duoc.bff_service.dto.Ticket;
import com.duoc.bff_service.exception.ConflictoException;
import com.duoc.bff_service.exception.ServicioException;
import com.duoc.bff_service.exception.ServicioNoDisponibleException;
import com.duoc.bff_service.exception.SinRespuestaException;
import com.duoc.bff_service.mensajeria.CompraRechazadaException;
import com.duoc.bff_service.mensajeria.MensajeCompra;
import com.duoc.bff_service.mensajeria.Publicador;
import com.duoc.bff_service.seguridad.UsuarioActual;
import com.duoc.bff_service.solicitud.EstadoSolicitud;
import com.duoc.bff_service.solicitud.SolicitudCompra;
import com.duoc.bff_service.solicitud.SolicitudRepository;
import org.springframework.amqp.AmqpException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Orquesta la compra: el cliente deja su solicitud en la cola y, al procesarla, se compra y se emite el ticket. */
@Service
public class CompraService {

    private final EventosCliente eventos;
    private final SolicitudRepository solicitudes;
    private final Publicador publicador;
    private final ColasProperties colas;
    private final UsuarioActual usuario;
    private final JsonMapper json;
    private final Clock reloj;

    public CompraService(EventosCliente eventos, SolicitudRepository solicitudes, Publicador publicador,
                         ColasProperties colas, UsuarioActual usuario, JsonMapper json, Clock reloj) {
        this.eventos = eventos;
        this.solicitudes = solicitudes;
        this.publicador = publicador;
        this.colas = colas;
        this.usuario = usuario;
        this.json = json;
        this.reloj = reloj;
    }

    /** Calcula el resumen con el precio del evento y publica la solicitud en la cola. */
    public CompraAceptada solicitar(CompraNueva req) {
        String comprador = usuario.nombre();
        Evento evento = eventos.evento(req.eventoId());
        if (req.cantidad() > evento.entradasDisponibles()) {
            throw new ConflictoException("No hay entradas suficientes para '" + evento.nombre() + "': disponibles "
                    + evento.entradasDisponibles() + ", solicitadas " + req.cantidad());
        }
        String id = UUID.randomUUID().toString();
        LocalDateTime ahora = LocalDateTime.now(reloj).withNano(0);
        BigDecimal total = evento.precio().multiply(BigDecimal.valueOf(req.cantidad()));
        // Primero se guarda: así el consumidor siempre encuentra la solicitud del mensaje que recibe
        solicitudes.crear(new SolicitudCompra(id, comprador, evento.id(), evento.nombre(), req.cantidad(),
                evento.precio(), total, EstadoSolicitud.PENDIENTE, null, null, null, ahora, null));
        MensajeCompra mensaje = new MensajeCompra(id, ahora, comprador, evento.id(), evento.nombre(), req.cantidad(),
                total, req.nombreAsistente().trim(), req.correoAsistente().trim().toLowerCase(Locale.ROOT));
        try {
            publicador.solicitud(id, json.writeValueAsBytes(mensaje));
        } catch (AmqpException e) {
            solicitudes.rechazada(id, "La solicitud no llegó a la cola " + colas.solicitudes());
            throw e;
        }
        return new CompraAceptada(id, EstadoSolicitud.PENDIENTE, colas.solicitudes(),
                new CompraAceptada.Resumen(evento.id(), evento.nombre(), evento.fecha(), evento.lugar(),
                        req.cantidad(), evento.precio(), total));
    }

    /** El admin ve todas las solicitudes; el cliente, solo las suyas. */
    public List<SolicitudCompra> listar() {
        return solicitudes.listar(usuario.esAdmin() ? null : usuario.nombre());
    }

    /**
     * Completa una solicitud leída de la cola. Lanza CompraRechazadaException si el mensaje debe ir a la cola de
     * errores; cualquier otra excepción indica que el mensaje debe volver a la cola para reintentarlo.
     */
    public Detalle completar(MensajeCompra m) {
        SolicitudCompra s = solicitudes.buscar(m.id())
                .orElseThrow(() -> new CompraRechazadaException("No existe la solicitud " + m.id()));
        Long compraId = switch (s.estado()) {
            case COMPLETADA, RECHAZADA -> null;
            case COMPRADA -> s.compraId();
            case PENDIENTE -> solicitudes.tomar(m.id()) ? comprar(m) : null;
            case PROCESANDO -> throw rechazo(m, "Un intento anterior se interrumpió y no se sabe si la compra quedó "
                    + "registrada. No se repite para no comprar dos veces");
        };
        if (compraId == null) {
            return new Detalle(m.id(), m.usuario(), Resultado.REPETIDA, s.compraId(), s.ticketId(), null);
        }
        Long ticketId = emitirTicket(m, compraId, s.estado() == EstadoSolicitud.COMPRADA);
        solicitudes.completada(m.id(), ticketId);
        return new Detalle(m.id(), m.usuario(), Resultado.COMPLETADA, compraId, ticketId, null);
    }

    private Long comprar(MensajeCompra m) {
        Long compraId;
        try {
            compraId = eventos.comprar(m.eventoId(), m.usuario(), m.cantidad());
        } catch (ServicioNoDisponibleException e) {
            solicitudes.devolver(m.id());
            throw e;
        } catch (SinRespuestaException e) {
            throw rechazo(m, "eventos-service no respondió y no se sabe si la compra quedó registrada. "
                    + "No se repite para no comprar dos veces");
        } catch (ServicioException e) {
            if (e.esPorElToken()) {
                solicitudes.devolver(m.id());
                throw e;
            }
            throw rechazo(m, e.getMessage());
        }
        solicitudes.comprada(m.id(), compraId);
        return compraId;
    }

    private Long emitirTicket(MensajeCompra m, Long compraId, boolean reintento) {
        try {
            return eventos.generarTicket(compraId, m.nombreAsistente(), m.correoAsistente());
        } catch (ServicioException e) {
            if (e.esPorElToken()) {
                throw e;
            }
            if (reintento && e.status().isSameCodeAs(HttpStatus.CONFLICT)) {
                // El intento anterior alcanzó a generar el ticket: se recupera su id
                return eventos.tickets().stream()
                        .filter(t -> compraId.equals(t.compraId()) && !"ELIMINADO".equals(t.estado()))
                        .map(Ticket::id).findFirst().orElseThrow(() -> sinTicket(m, compraId, e.getMessage()));
            }
            throw sinTicket(m, compraId, e.getMessage());
        } catch (SinRespuestaException e) {
            throw sinTicket(m, compraId, e.getMessage());
        }
    }

    private CompraRechazadaException rechazo(MensajeCompra m, String motivo) {
        solicitudes.rechazada(m.id(), motivo);
        return new CompraRechazadaException(motivo);
    }

    private CompraRechazadaException sinTicket(MensajeCompra m, Long compraId, String causa) {
        String motivo = "La compra " + compraId + " quedó registrada, pero no se pudo generar su ticket: " + causa;
        solicitudes.sinTicket(m.id(), motivo);
        return new CompraRechazadaException(motivo);
    }
}
