package com.duoc.eventos_service.controller;

import com.duoc.eventos_service.dto.ErroresColaResponse;
import com.duoc.eventos_service.dto.ResumenProcesoResponse;
import com.duoc.eventos_service.mensajeria.ConsumidorTickets;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/cola")
public class ColaController {

    private static final String RANGO = "El parámetro 'maximo' debe estar entre 1 y 500";

    private final ConsumidorTickets consumidor;

    public ColaController(ConsumidorTickets consumidor) {
        this.consumidor = consumidor;
    }

    /** Consume los mensajes pendientes de la cola 1 y los guarda en la tabla tickets_cola. */
    @PostMapping("/procesar")
    public ResumenProcesoResponse procesar(
            @RequestParam(defaultValue = "100") @Min(value = 1, message = RANGO) @Max(value = 500, message = RANGO)
            int maximo) {
        return consumidor.procesar(maximo);
    }

    /** Muestra los mensajes de la cola 2 con su motivo, sin sacarlos de la cola. */
    @GetMapping("/errores")
    public ErroresColaResponse errores(
            @RequestParam(defaultValue = "100") @Min(value = 1, message = RANGO) @Max(value = 500, message = RANGO)
            int maximo) {
        return consumidor.errores(maximo);
    }
}
