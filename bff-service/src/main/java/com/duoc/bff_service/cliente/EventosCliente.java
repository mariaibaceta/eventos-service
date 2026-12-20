package com.duoc.bff_service.cliente;

import com.duoc.bff_service.dto.Evento;
import com.duoc.bff_service.dto.EventoNuevo;
import com.duoc.bff_service.dto.Ticket;
import com.duoc.bff_service.exception.ServicioException;
import com.duoc.bff_service.exception.ServicioNoDisponibleException;
import com.duoc.bff_service.exception.SinRespuestaException;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** Llamadas a eventos-service. Traduce sus errores para que el BFF sepa si la operación alcanzó a ejecutarse. */
@Component
public class EventosCliente {

    private final RestClient http;

    public EventosCliente(RestClient eventosRestClient) {
        this.http = eventosRestClient;
    }

    private record Creado(Long id) {
    }

    private record Historial(List<Ticket> tickets) {
    }

    private record ErrorRemoto(String mensaje, List<String> detalles) {
    }

    public List<Evento> eventos() {
        return llamar(() -> http.get().uri("/api/eventos").retrieve()
                .body(new ParameterizedTypeReference<List<Evento>>() { }));
    }

    public Evento evento(Long id) {
        return llamar(() -> http.get().uri("/api/eventos/{id}", id).retrieve().body(Evento.class));
    }

    public Evento crearEvento(EventoNuevo evento) {
        return llamar(() -> http.post().uri("/api/eventos").body(evento).retrieve().body(Evento.class));
    }

    /** Registra la compra y devuelve su id. */
    public Long comprar(Long eventoId, String usuario, int cantidad) {
        return llamar(() -> http.post().uri("/api/compras")
                .body(Map.of("eventoId", eventoId, "usuario", usuario, "cantidad", cantidad))
                .retrieve().body(Creado.class)).id();
    }

    /** Genera el ticket PDF de la compra (EFS + S3) y devuelve su id. */
    public Long generarTicket(Long compraId, String nombreAsistente, String correoAsistente) {
        return llamar(() -> http.post().uri("/api/tickets")
                .body(Map.of("compraId", compraId, "nombreAsistente", nombreAsistente, "correoAsistente",
                        correoAsistente))
                .retrieve().body(Creado.class)).id();
    }

    /** Historial de tickets: eventos-service entrega todos al admin y solo los propios al cliente. */
    public List<Ticket> tickets() {
        return llamar(() -> http.get().uri("/api/tickets/historial").retrieve().body(Historial.class)).tickets();
    }

    public ResponseEntity<byte[]> descargarTicket(Long id) {
        return llamar(() -> http.get().uri("/api/tickets/{id}/descargar", id).retrieve().toEntity(byte[].class));
    }

    private static <T> T llamar(Supplier<T> llamada) {
        try {
            return llamada.get();
        } catch (RestClientResponseException e) {
            throw traducir(e);
        } catch (ResourceAccessException e) {
            throw noSeConecto(e) ? new ServicioNoDisponibleException(e) : new SinRespuestaException(e);
        }
    }

    private static ServicioException traducir(RestClientResponseException e) {
        ErrorRemoto error = null;
        try {
            error = e.getResponseBodyAs(ErrorRemoto.class);
        } catch (RuntimeException ignorada) {
            // La respuesta no era el JSON de error habitual: se informa solo el código
        }
        return error == null || error.mensaje() == null
                ? new ServicioException(e.getStatusCode(), "eventos-service respondió " + e.getStatusCode().value(), null)
                : new ServicioException(e.getStatusCode(), error.mensaje(), error.detalles());
    }

    private static boolean noSeConecto(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ConnectException || t instanceof HttpConnectTimeoutException
                    || t instanceof UnknownHostException) {
                return true;
            }
        }
        return false;
    }
}
