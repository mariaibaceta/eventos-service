package com.duoc.eventos_service;

import com.duoc.eventos_service.dto.TicketResponse;
import com.duoc.eventos_service.mensajeria.ProductorTickets;
import com.duoc.eventos_service.mensajeria.Publicador;
import com.duoc.eventos_service.model.TicketProcesado;
import com.duoc.eventos_service.model.TipoOperacion;
import com.duoc.eventos_service.repository.TicketProcesadoRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Productor, consumidor y cola de errores contra un RabbitMQ real. */
class ColasTest extends PruebaBase {

    @Autowired
    private RabbitTemplate rabbit;

    @Autowired
    private TicketProcesadoRepository procesados;

    @Autowired
    private JsonMapper json;

    @Autowired
    private Clock reloj;

    @Autowired
    private Binding enlaceCola1;

    private long enCola(String cola) {
        return rabbitAdmin.getQueueInfo(cola).getMessageCount();
    }

    private String nuevoTicket(String evento) throws Exception {
        return generarTicket(crearCompra(crearEvento(evento, "10000", 20), usuarioNuevo("cola"), 2));
    }

    private List<TicketProcesado> guardados(long ticketId) {
        return procesados.findAll().stream().filter(p -> p.getTicketId() == ticketId).toList();
    }

    @Test
    @DisplayName("Generar, subir, modificar y eliminar envían los datos del ticket a la cola 1")
    void cadaOperacionPublicaEnCola1() throws Exception {
        String ticket = nuevoTicket("Productor");
        long id = id(ticket);
        assertThat((String) JsonPath.read(ticket, "$.mensaje.cola")).isEqualTo(colas.cola1());
        mvc.perform(post("/api/tickets/" + id + "/subir")).andExpect(status().isOk());
        mvc.perform(put("/api/tickets/" + id).contentType(MediaType.APPLICATION_JSON).content("{\"cantidad\":3}"))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/tickets/" + id)).andExpect(status().isOk());

        assertThat(enCola(colas.cola1())).isEqualTo(4);
        assertThat(enCola(colas.cola2())).isZero();
        for (String operacion : List.of("GENERADO", "SUBIDO", "MODIFICADO", "ELIMINADO")) {
            Message mensaje = rabbit.receive(colas.cola1());
            String cuerpo = new String(mensaje.getBody(), java.nio.charset.StandardCharsets.UTF_8);
            assertThat((String) JsonPath.read(cuerpo, "$.operacion")).isEqualTo(operacion);
            assertThat(((Number) JsonPath.read(cuerpo, "$.ticketId")).longValue()).isEqualTo(id);
            assertThat((String) JsonPath.read(cuerpo, "$.evento")).isEqualTo("Productor");
            assertThat((String) JsonPath.read(cuerpo, "$.id"))
                    .isEqualTo(mensaje.getMessageProperties().getMessageId());
        }
    }

    @Test
    @DisplayName("Una solicitud rechazada (400, 404, 409) no cambia ningún ticket y no publica mensajes")
    void solicitudRechazadaNoPublica() throws Exception {
        mvc.perform(delete("/api/tickets/99999")).andExpect(status().isNotFound());
        mvc.perform(post("/api/tickets").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        assertThat(enCola(colas.cola1()) + enCola(colas.cola2())).isZero();
    }

    @Test
    @DisplayName("Procesar: los mensajes salen de la cola 1 y quedan en la tabla tickets_cola")
    void procesarGuardaEnLaBase() throws Exception {
        String ticket = nuevoTicket("Consumidor");
        long id = id(ticket);
        mvc.perform(put("/api/tickets/" + id).contentType(MediaType.APPLICATION_JSON).content("{\"cantidad\":3}"))
                .andExpect(status().isOk());

        mvc.perform(post("/api/cola/procesar").param("maximo", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leidos").value(1))
                .andExpect(jsonPath("$.pendientes").value(1));
        mvc.perform(post("/api/cola/procesar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leidos").value(1))
                .andExpect(jsonPath("$.guardados").value(1))
                .andExpect(jsonPath("$.enviadosAErrores").value(0))
                .andExpect(jsonPath("$.pendientes").value(0))
                .andExpect(jsonPath("$.mensajes[0].operacion").value("MODIFICADO"));

        List<TicketProcesado> filas = guardados(id);
        assertThat(filas).extracting(TicketProcesado::getOperacion)
                .containsExactlyInAnyOrder(TipoOperacion.GENERADO, TipoOperacion.MODIFICADO);
        assertThat(filas).filteredOn(f -> f.getOperacion() == TipoOperacion.GENERADO).first().satisfies(f -> {
            assertThat(f.getMensajeId()).isEqualTo(JsonPath.read(ticket, "$.mensaje.id"));
            assertThat(f.getChecksumSha256()).isEqualTo(JsonPath.read(ticket, "$.checksumSha256"));
            assertThat(f.getPrecioTotal()).isEqualByComparingTo("20000");
            assertThat(f.getFechaProcesamiento()).isNotNull();
        });
        assertThat(enCola(colas.cola1()) + enCola(colas.cola2())).isZero();
        mvc.perform(post("/api/cola/procesar")).andExpect(jsonPath("$.leidos").value(0));
        mvc.perform(post("/api/cola/procesar").param("maximo", "0")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Ticket eliminado antes de procesar: su mensaje pasa a la cola 2 con el motivo; la eliminación se guarda")
    void ticketEliminadoVaACola2() throws Exception {
        long id = id(nuevoTicket("Fallido"));
        mvc.perform(delete("/api/tickets/" + id)).andExpect(status().isOk());

        mvc.perform(post("/api/cola/procesar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leidos").value(2))
                .andExpect(jsonPath("$.guardados").value(1))
                .andExpect(jsonPath("$.enviadosAErrores").value(1))
                .andExpect(jsonPath("$.mensajes[0].resultado").value("ENVIADO_A_ERRORES"))
                .andExpect(jsonPath("$.mensajes[0].motivo", containsString("fue eliminado")));
        assertThat(guardados(id)).extracting(TicketProcesado::getOperacion).containsExactly(TipoOperacion.ELIMINADO);

        // Consultar los errores no los saca de la cola
        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/api/cola/errores"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(1))
                    .andExpect(jsonPath("$.mensajes[0].origen").value("CONSUMO"))
                    .andExpect(jsonPath("$.mensajes[0].motivo", containsString("fue eliminado")))
                    .andExpect(jsonPath("$.mensajes[0].contenido.ticketId").value((int) id));
        }
    }

    @Test
    @DisplayName("Mensaje ilegible o incompleto: pasa a la cola 2 sin detener a los demás")
    void mensajeInvalidoVaACola2() throws Exception {
        rabbit.send(colas.exchange(), colas.cola1(), MessageBuilder.withBody("no es json".getBytes()).build());
        rabbit.send(colas.exchange(), colas.cola1(), MessageBuilder.withBody("{\"id\":\"x\"}".getBytes()).build());
        nuevoTicket("Valido");

        mvc.perform(post("/api/cola/procesar"))
                .andExpect(jsonPath("$.guardados").value(1))
                .andExpect(jsonPath("$.enviadosAErrores").value(2));
        mvc.perform(get("/api/cola/errores"))
                .andExpect(jsonPath("$.mensajes[0].contenido").value("no es json"))
                .andExpect(jsonPath("$.mensajes[1].motivo", containsString("ticketId")));
    }

    @Test
    @DisplayName("Dead Letter Exchange: un mensaje rechazado en la cola 1 termina en la cola 2")
    void rechazoPasaPorElDlx() throws Exception {
        nuevoTicket("DLX");
        rabbit.execute(canal -> {
            canal.basicReject(canal.basicGet(colas.cola1(), false).getEnvelope().getDeliveryTag(), false);
            return null;
        });
        for (int i = 0; i < 50 && enCola(colas.cola2()) == 0; i++) {
            Thread.sleep(100);
        }
        mvc.perform(get("/api/cola/errores"))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.mensajes[0].motivo", containsString("Rechazado")))
                .andExpect(jsonPath("$.mensajes[0].contenido.evento").value("DLX"));
    }

    @Test
    @DisplayName("Un mensaje reentregado no se guarda dos veces")
    void mensajeRepetido() throws Exception {
        long id = id(nuevoTicket("Repetido"));
        Message mensaje = rabbit.receive(colas.cola1());
        rabbit.send(colas.exchange(), colas.cola1(), mensaje);
        rabbit.send(colas.exchange(), colas.cola1(), mensaje);

        mvc.perform(post("/api/cola/procesar"))
                .andExpect(jsonPath("$.guardados").value(1))
                .andExpect(jsonPath("$.repetidos").value(1));
        assertThat(guardados(id)).hasSize(1);
        assertThat(enCola(colas.cola2())).isZero();
    }

    @Test
    @DisplayName("Si falla S3, los datos del ticket van a la cola 2, tanto al generar como al subir")
    void fallaDeS3VaACola2() throws Exception {
        s3.setCaido(true);
        String ticket = nuevoTicket("Sin S3");
        assertThat((String) JsonPath.read(ticket, "$.estado")).isEqualTo("GENERADO");
        assertThat((String) JsonPath.read(ticket, "$.mensaje.cola")).isEqualTo(colas.cola2());
        mvc.perform(post("/api/tickets/" + id(ticket) + "/subir")).andExpect(status().isInternalServerError());

        assertThat(enCola(colas.cola1())).isZero();
        mvc.perform(get("/api/cola/errores"))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.mensajes[*].origen", everyItem(is("OPERACION"))))
                .andExpect(jsonPath("$.mensajes[0].motivo", containsString("no se pudo subir a S3")))
                .andExpect(jsonPath("$.mensajes[1].contenido.operacion").value("SUBIDO"));
    }

    @Test
    @DisplayName("Si la cola 1 no recibe el mensaje, el productor lo envía a la cola 2 con el motivo")
    void cola1NoEnrutaVaACola2() throws Exception {
        rabbitAdmin.removeBinding(enlaceCola1);
        try {
            String ticket = nuevoTicket("Sin enlace");
            assertThat((String) JsonPath.read(ticket, "$.mensaje.cola")).isEqualTo(colas.cola2());
        } finally {
            rabbitAdmin.declareBinding(enlaceCola1);
        }
        mvc.perform(get("/api/cola/errores"))
                .andExpect(jsonPath("$.mensajes[0].origen").value("PUBLICACION"))
                .andExpect(jsonPath("$.mensajes[0].motivo", containsString("enrutar")));
    }

    @Test
    @DisplayName("Con RabbitMQ caído, la operación del ticket termina igual y la respuesta lo informa")
    void rabbitCaidoNoDetieneLaOperacion() throws Exception {
        TicketResponse ticket = json.readValue(nuevoTicket("Sin broker"), TicketResponse.class);
        CachingConnectionFactory sinBroker = new CachingConnectionFactory("localhost", 1);
        try {
            ProductorTickets productor = new ProductorTickets(new Publicador(new RabbitTemplate(sinBroker), colas),
                    colas, json, reloj);
            TicketResponse r = productor.ejecutar(TipoOperacion.SUBIDO, ticket.id(), null, () -> ticket);
            assertThat(r.id()).isEqualTo(ticket.id());
            assertThat(r.mensaje().cola()).isNull();
            assertThat(r.mensaje().motivo()).contains("RabbitMQ no está disponible");
        } finally {
            sinBroker.destroy();
        }
    }
}
