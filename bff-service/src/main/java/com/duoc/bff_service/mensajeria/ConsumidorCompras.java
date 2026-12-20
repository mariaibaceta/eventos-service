package com.duoc.bff_service.mensajeria;

import com.duoc.bff_service.config.ColasProperties;
import com.duoc.bff_service.dto.ErroresCola;
import com.duoc.bff_service.dto.ErroresCola.MensajeConError;
import com.duoc.bff_service.dto.ResultadoProceso;
import com.duoc.bff_service.dto.ResultadoProceso.Detalle;
import com.duoc.bff_service.dto.ResultadoProceso.Resultado;
import com.duoc.bff_service.servicio.CompraService;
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
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * Consumidor bajo demanda: lee la cola de solicitudes cuando el admin llama al endpoint y completa cada compra.
 * Un mensaje sale de la cola solo cuando la compra terminó o cuando la cola de errores confirmó que lo recibió.
 */
@Service
public class ConsumidorCompras {

    private static final Logger LOG = LoggerFactory.getLogger(ConsumidorCompras.class);

    /** El API Gateway corta a los 30 segundos: después de este tiempo no se toman más mensajes. */
    private static final Duration TIEMPO_MAXIMO = Duration.ofSeconds(12);

    private final RabbitTemplate rabbit;
    private final Publicador publicador;
    private final CompraService compras;
    private final ColasProperties colas;
    private final JsonMapper json;
    private final Validator validador;

    public ConsumidorCompras(RabbitTemplate rabbit, Publicador publicador, CompraService compras,
                             ColasProperties colas, JsonMapper json, Validator validador) {
        this.rabbit = rabbit;
        this.publicador = publicador;
        this.compras = compras;
        this.colas = colas;
        this.json = json;
        this.validador = validador;
    }

    /** Procesa hasta 'maximo' solicitudes, en orden de llegada. */
    public ResultadoProceso procesar(int maximo) {
        long limite = System.nanoTime() + TIEMPO_MAXIMO.toNanos();
        // RabbitTemplate envuelve lo que se lanza dentro de execute: la falla se guarda y se lanza afuera
        AtomicReference<RuntimeException> falla = new AtomicReference<>();
        ResultadoProceso resultado = rabbit.execute(canal -> {
            List<Detalle> detalles = new ArrayList<>();
            String aviso = null;
            GetResponse entrega;
            while (detalles.size() < maximo && System.nanoTime() < limite
                    && (entrega = canal.basicGet(colas.solicitudes(), false)) != null) {
                try {
                    detalles.add(procesar(canal, entrega));
                } catch (RuntimeException e) {
                    // La falla no es del mensaje (eventos-service caído o token vencido): vuelve a la cola
                    canal.basicNack(entrega.getEnvelope().getDeliveryTag(), false, true);
                    LOG.warn("Se detuvo el proceso de la cola {}", colas.solicitudes(), e);
                    falla.set(e);
                    aviso = "El proceso se detuvo: " + e.getMessage();
                    break;
                }
            }
            return new ResultadoProceso(detalles.size(), contar(detalles, Resultado.COMPLETADA),
                    contar(detalles, Resultado.REPETIDA), contar(detalles, Resultado.ENVIADA_A_ERRORES),
                    canal.messageCount(colas.solicitudes()), aviso, detalles);
        });
        if (falla.get() != null && resultado.leidas() == 0) {
            throw falla.get();
        }
        return resultado;
    }

    private Detalle procesar(Channel canal, GetResponse entrega) throws IOException {
        long etiqueta = entrega.getEnvelope().getDeliveryTag();
        String mensajeId = entrega.getProps().getMessageId();
        MensajeCompra mensaje = null;
        try {
            mensaje = leer(entrega.getBody());
            Detalle detalle = compras.completar(mensaje);
            canal.basicAck(etiqueta, false);
            return detalle;
        } catch (CompraRechazadaException e) {
            rechazar(canal, etiqueta, mensajeId, entrega.getBody(), e.getMessage());
            return new Detalle(mensajeId, mensaje == null ? null : mensaje.usuario(), Resultado.ENVIADA_A_ERRORES,
                    null, null, e.getMessage());
        }
    }

    private MensajeCompra leer(byte[] contenido) {
        MensajeCompra mensaje;
        try {
            mensaje = json.readValue(contenido, MensajeCompra.class);
        } catch (JacksonException e) {
            throw new CompraRechazadaException("El contenido no es una solicitud de compra válida");
        }
        if (mensaje == null) {
            throw new CompraRechazadaException("El mensaje está vacío");
        }
        String faltantes = validador.validate(mensaje).stream().map(v -> v.getPropertyPath().toString()).sorted()
                .collect(Collectors.joining(", "));
        if (!faltantes.isEmpty()) {
            throw new CompraRechazadaException("Faltan datos obligatorios: " + faltantes);
        }
        return mensaje;
    }

    /**
     * Envía el mensaje a la cola de errores con su motivo y lo saca de la cola de solicitudes. Si esa publicación
     * falla, lo rechaza sin reencolar: RabbitMQ lo pasa igual por el Dead Letter Exchange, aunque sin el motivo.
     */
    private void rechazar(Channel canal, long etiqueta, String mensajeId, byte[] contenido, String motivo)
            throws IOException {
        LOG.warn("Solicitud {} a la cola {}: {}", mensajeId, colas.errores(), motivo);
        try {
            publicador.error(mensajeId, contenido, motivo);
            canal.basicAck(etiqueta, false);
        } catch (AmqpException e) {
            LOG.warn("La solicitud {} pasa a {} por el Dead Letter Exchange", mensajeId, colas.errores(), e);
            canal.basicReject(etiqueta, false);
        }
    }

    /** Muestra hasta 'maximo' mensajes de la cola de errores y los devuelve a la cola. */
    public ErroresCola errores(int maximo) {
        return rabbit.execute(canal -> {
            long total = canal.messageCount(colas.errores());
            List<MensajeConError> mensajes = new ArrayList<>();
            long ultima = 0;
            try {
                GetResponse entrega;
                while (mensajes.size() < maximo && (entrega = canal.basicGet(colas.errores(), false)) != null) {
                    ultima = entrega.getEnvelope().getDeliveryTag();
                    mensajes.add(conError(entrega));
                }
            } finally {
                if (ultima > 0) {
                    canal.basicNack(ultima, true, true);
                }
            }
            return new ErroresCola(colas.errores(), total, mensajes);
        });
    }

    private MensajeConError conError(GetResponse entrega) {
        Map<String, Object> cabeceras = entrega.getProps().getHeaders() == null ? Map.of()
                : entrega.getProps().getHeaders();
        Object motivo = cabeceras.getOrDefault(Publicador.CABECERA_MOTIVO,
                "Rechazado en la cola " + colas.solicitudes());
        Object contenido;
        try {
            contenido = json.readValue(entrega.getBody(), Object.class);
        } catch (JacksonException e) {
            contenido = new String(entrega.getBody(), StandardCharsets.UTF_8);
        }
        return new MensajeConError(entrega.getProps().getMessageId(), motivo.toString(), contenido);
    }

    private static int contar(List<Detalle> detalles, Resultado resultado) {
        return (int) detalles.stream().filter(d -> d.resultado() == resultado).count();
    }
}
