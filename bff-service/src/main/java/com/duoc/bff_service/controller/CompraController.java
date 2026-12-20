package com.duoc.bff_service.controller;

import com.duoc.bff_service.dto.CompraAceptada;
import com.duoc.bff_service.dto.CompraNueva;
import com.duoc.bff_service.dto.ErroresCola;
import com.duoc.bff_service.dto.ResultadoProceso;
import com.duoc.bff_service.mensajeria.ConsumidorCompras;
import com.duoc.bff_service.servicio.CompraService;
import com.duoc.bff_service.solicitud.SolicitudCompra;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Orquestación de las colas de compras: un endpoint produce el mensaje y otro lo consume. */
@RestController
@RequestMapping("/bff/compras")
public class CompraController {

    private static final String RANGO = "El parámetro 'maximo' debe estar entre 1 y 100";

    private final CompraService servicio;
    private final ConsumidorCompras consumidor;

    public CompraController(CompraService servicio, ConsumidorCompras consumidor) {
        this.servicio = servicio;
        this.consumidor = consumidor;
    }

    /** Produce: deja la solicitud en la cola y responde con el resumen de la compra. */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public CompraAceptada solicitar(@Valid @RequestBody CompraNueva req) {
        return servicio.solicitar(req);
    }

    /** Estado de las solicitudes: todas para el admin, las propias para el cliente. */
    @GetMapping
    public List<SolicitudCompra> listar() {
        return servicio.listar();
    }

    /** Consume: lee la cola, registra cada compra y genera su ticket en eventos-service. */
    @PostMapping("/procesar")
    public ResultadoProceso procesar(
            @RequestParam(defaultValue = "20") @Min(value = 1, message = RANGO) @Max(value = 100, message = RANGO)
            int maximo) {
        return consumidor.procesar(maximo);
    }

    /** Muestra la cola de errores con el motivo de cada mensaje, sin sacarlos de la cola. */
    @GetMapping("/errores")
    public ErroresCola errores(
            @RequestParam(defaultValue = "20") @Min(value = 1, message = RANGO) @Max(value = 100, message = RANGO)
            int maximo) {
        return consumidor.errores(maximo);
    }
}
