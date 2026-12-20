package com.duoc.bff_service.controller;

import com.duoc.bff_service.cliente.EventosCliente;
import com.duoc.bff_service.config.SecurityConfig;
import com.duoc.bff_service.dto.Evento;
import com.duoc.bff_service.dto.EventoNuevo;
import com.duoc.bff_service.dto.Perfil;
import com.duoc.bff_service.dto.Ticket;
import com.duoc.bff_service.seguridad.UsuarioActual;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Datos que necesitan las pantallas del frontend, obtenidos de eventos-service con el token del usuario. */
@RestController
@RequestMapping("/bff")
public class FrontendController {

    private static final String CHECKSUM = "X-Checksum-SHA256";

    private final EventosCliente eventos;
    private final UsuarioActual usuario;

    public FrontendController(EventosCliente eventos, UsuarioActual usuario) {
        this.eventos = eventos;
        this.usuario = usuario;
    }

    @GetMapping("/perfil")
    public Perfil perfil() {
        return new Perfil(usuario.nombre(), usuario.esAdmin() ? SecurityConfig.ADMIN : SecurityConfig.CLIENTE);
    }

    @GetMapping("/eventos")
    public List<Evento> eventos() {
        return eventos.eventos();
    }

    @PostMapping("/eventos")
    @ResponseStatus(HttpStatus.CREATED)
    public Evento crearEvento(@RequestBody EventoNuevo evento) {
        return eventos.crearEvento(evento);
    }

    @GetMapping("/tickets")
    public List<Ticket> tickets() {
        return eventos.tickets();
    }

    /** Entrega el PDF con el nombre y el checksum que envió eventos-service. */
    @GetMapping("/tickets/{id}/descargar")
    public ResponseEntity<byte[]> descargar(@PathVariable Long id) {
        ResponseEntity<byte[]> pdf = eventos.descargarTicket(id);
        ResponseEntity.BodyBuilder respuesta = ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF);
        for (String cabecera : List.of(HttpHeaders.CONTENT_DISPOSITION, CHECKSUM)) {
            String valor = pdf.getHeaders().getFirst(cabecera);
            if (valor != null) {
                respuesta.header(cabecera, valor);
            }
        }
        return respuesta.body(pdf.getBody());
    }
}
