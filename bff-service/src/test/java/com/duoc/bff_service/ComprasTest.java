package com.duoc.bff_service;

import com.duoc.bff_service.mensajeria.MensajeCompra;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Productor, consumidor, cola de errores e idempotencia de las compras, contra RabbitMQ y PostgreSQL reales. */
class ComprasTest extends PruebaBase {

    @Autowired
    private RabbitTemplate rabbit;

    @Autowired
    private JsonMapper json;

    @Autowired
    private Binding enlaceSolicitudes;

    private long enCola(String cola) {
        return rabbitAdmin.getQueueInfo(cola).getMessageCount();
    }

    private ResultActions solicitar(String usuario, int cantidad) throws Exception {
        return mvc.perform(como("cliente", usuario, post("/bff/compras")).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"eventoId":1,"cantidad":%d,"nombreAsistente":"Ana Pérez","correoAsistente":"Ana@Correo.cl",
                         "usuario":"otra.persona"}""".formatted(cantidad)));
    }

    private String solicitudAceptada(String usuario, int cantidad) throws Exception {
        return JsonPath.read(solicitar(usuario, cantidad).andExpect(status().isAccepted()).andReturn().getResponse()
                .getContentAsString(), "$.solicitudId");
    }

    private ResultActions procesar() throws Exception {
        return mvc.perform(como("admin", "organizador", post("/bff/compras/procesar")));
    }

    private String estado(String id) {
        return jdbc.sql("select estado from solicitudes_compra where id = ?").param(id).query(String.class).single();
    }

    @Test
    @DisplayName("Produce: responde 202 con el resumen y deja el mensaje en compras.solicitudes, sin comprar todavía")
    void solicitarPublicaEnLaCola() throws Exception {
        String id = JsonPath.read(solicitar("ana", 3)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.cola").value("compras.solicitudes"))
                .andExpect(jsonPath("$.resumen.evento").value("Festival"))
                .andExpect(jsonPath("$.resumen.fecha").value("2027-03-20T20:00:00"))
                .andExpect(jsonPath("$.resumen.cantidad").value(3))
                .andExpect(jsonPath("$.resumen.precioUnitario").value(25000))
                .andExpect(jsonPath("$.resumen.precioTotal").value(75000))
                .andReturn().getResponse().getContentAsString(), "$.solicitudId");

        assertThat(EVENTOS.compras()).isEmpty();
        assertThat(estado(id)).isEqualTo("PENDIENTE");
        Message mensaje = rabbit.receive(colas.solicitudes());
        assertThat(mensaje.getMessageProperties().getMessageId()).isEqualTo(id);
        MensajeCompra contenido = json.readValue(mensaje.getBody(), MensajeCompra.class);
        // El usuario sale del token aunque el cuerpo traiga otro
        assertThat(contenido.usuario()).isEqualTo("ana");
        assertThat(contenido.nombreAsistente()).isEqualTo("Ana Pérez");
        assertThat(contenido.correoAsistente()).isEqualTo("ana@correo.cl");
    }

    @Test
    @DisplayName("Consume: registra la compra a nombre del cliente, genera su ticket y vacía la cola")
    void procesarCompraYGeneraTicket() throws Exception {
        String id = solicitudAceptada("ana", 2);

        procesar().andExpect(status().isOk())
                .andExpect(jsonPath("$.leidas").value(1))
                .andExpect(jsonPath("$.completadas").value(1))
                .andExpect(jsonPath("$.enviadasAErrores").value(0))
                .andExpect(jsonPath("$.pendientes").value(0))
                .andExpect(jsonPath("$.solicitudes[0].solicitudId").value(id))
                .andExpect(jsonPath("$.solicitudes[0].compraId").value(100))
                .andExpect(jsonPath("$.solicitudes[0].ticketId").value(500));

        assertThat(EVENTOS.compras()).containsExactly(new FakeEventosService.Compra(100, "ana", 2));
        assertThat(estado(id)).isEqualTo("COMPLETADA");
        assertThat(enCola(colas.solicitudes()) + enCola(colas.errores())).isZero();
        procesar().andExpect(jsonPath("$.leidas").value(0));
    }

    @Test
    @DisplayName("Dos solicitudes caben por separado, pero no juntas: la segunda va a compras.errores con el motivo")
    void sinCapacidadVaAErrores() throws Exception {
        String primera = solicitudAceptada("ana", 6);
        String segunda = solicitudAceptada("beto", 6);

        procesar().andExpect(status().isOk())
                .andExpect(jsonPath("$.leidas").value(2))
                .andExpect(jsonPath("$.completadas").value(1))
                .andExpect(jsonPath("$.enviadasAErrores").value(1))
                .andExpect(jsonPath("$.solicitudes[1].resultado").value("ENVIADA_A_ERRORES"))
                .andExpect(jsonPath("$.solicitudes[1].motivo", containsString("disponibles 4, solicitadas 6")));

        assertThat(estado(primera)).isEqualTo("COMPLETADA");
        assertThat(estado(segunda)).isEqualTo("RECHAZADA");
        // Consultar los errores no los saca de la cola
        for (int i = 0; i < 2; i++) {
            mvc.perform(como("admin", "organizador", get("/bff/compras/errores")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.cola").value("compras.errores"))
                    .andExpect(jsonPath("$.total").value(1))
                    .andExpect(jsonPath("$.mensajes[0].mensajeId").value(segunda))
                    .andExpect(jsonPath("$.mensajes[0].motivo", containsString("No hay entradas suficientes")))
                    .andExpect(jsonPath("$.mensajes[0].contenido.usuario").value("beto"));
        }
        // El cliente ve el motivo de su rechazo
        mvc.perform(como("cliente", "beto", get("/bff/compras")))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].estado").value("RECHAZADA"))
                .andExpect(jsonPath("$[0].motivo", containsString("disponibles 4")));
    }

    @Test
    @DisplayName("Un mensaje reentregado no vuelve a comprar")
    void mensajeRepetidoNoCompraDosVeces() throws Exception {
        solicitudAceptada("ana", 1);
        Message mensaje = rabbit.receive(colas.solicitudes());
        rabbit.send(colas.exchange(), colas.solicitudes(), mensaje);
        rabbit.send(colas.exchange(), colas.solicitudes(), mensaje);

        procesar().andExpect(jsonPath("$.completadas").value(1)).andExpect(jsonPath("$.repetidas").value(1));
        assertThat(EVENTOS.compras()).hasSize(1);
        assertThat(enCola(colas.errores())).isZero();
    }

    @Test
    @DisplayName("Proceso interrumpido después de comprar: al reintentar solo se genera el ticket que falta")
    void reintentoSoloGeneraElTicket() throws Exception {
        String id = solicitudAceptada("ana", 1);
        Message mensaje = rabbit.receive(colas.solicitudes());
        EVENTOS.fallarTickets(500);
        rabbit.send(colas.exchange(), colas.solicitudes(), mensaje);
        procesar().andExpect(jsonPath("$.enviadasAErrores").value(1))
                .andExpect(jsonPath("$.solicitudes[0].motivo", containsString("La compra 100 quedó registrada")));
        assertThat(estado(id)).isEqualTo("COMPRADA");

        EVENTOS.fallarTickets(0);
        rabbit.send(colas.exchange(), colas.solicitudes(), mensaje);
        procesar().andExpect(jsonPath("$.completadas").value(1)).andExpect(jsonPath("$.solicitudes[0].ticketId").value(500));
        assertThat(EVENTOS.compras()).hasSize(1);

        // El ticket ya existía, pero no quedó anotado: se recupera en lugar de fallar
        jdbc.sql("update solicitudes_compra set estado = 'COMPRADA', ticket_id = null where id = ?").param(id).update();
        rabbit.send(colas.exchange(), colas.solicitudes(), mensaje);
        procesar().andExpect(jsonPath("$.completadas").value(1)).andExpect(jsonPath("$.solicitudes[0].ticketId").value(500));
        assertThat(EVENTOS.tickets()).hasSize(1);
    }

    @Test
    @DisplayName("Sin respuesta de eventos-service al comprar: va a errores y no se repite, aunque el mensaje vuelva")
    void sinRespuestaNoSeRepite() throws Exception {
        String id = solicitudAceptada("ana", 1);
        Message mensaje = rabbit.receive(colas.solicitudes());
        EVENTOS.demorarCompras(1500);
        rabbit.send(colas.exchange(), colas.solicitudes(), mensaje);
        procesar().andExpect(jsonPath("$.enviadasAErrores").value(1))
                .andExpect(jsonPath("$.solicitudes[0].motivo", containsString("no se sabe si la compra quedó")));

        rabbit.send(colas.exchange(), colas.solicitudes(), mensaje);
        procesar().andExpect(jsonPath("$.repetidas").value(1));
        assertThat(EVENTOS.compras()).hasSize(1);

        // Proceso cortado a la mitad: tampoco se repite
        jdbc.sql("update solicitudes_compra set estado = 'PROCESANDO' where id = ?").param(id).update();
        rabbit.send(colas.exchange(), colas.solicitudes(), mensaje);
        procesar().andExpect(jsonPath("$.solicitudes[0].motivo", containsString("intento anterior")));
        assertThat(EVENTOS.compras()).hasSize(1);
    }

    @Test
    @DisplayName("Si el token de quien procesa no sirve, la solicitud vuelve a la cola y después se completa")
    void fallaAjenaAlMensajeLoDevuelveALaCola() throws Exception {
        String id = solicitudAceptada("ana", 1);
        EVENTOS.fallarCompras(401);
        procesar().andExpect(status().isUnauthorized()).andExpect(jsonPath("$.mensaje").value("Falla simulada"));
        assertThat(estado(id)).isEqualTo("PENDIENTE");
        assertThat(enCola(colas.errores())).isZero();

        EVENTOS.fallarCompras(0);
        procesar().andExpect(jsonPath("$.completadas").value(1));
    }

    @Test
    @DisplayName("Mensaje ilegible, incompleto o de una solicitud desconocida: va a errores sin detener a los demás")
    void mensajeInvalidoVaAErrores() throws Exception {
        for (String cuerpo : new String[]{"no es json", "{\"id\":\"x\"}", """
                {"id":"desconocida","fecha":"2026-12-19T10:00:00","usuario":"ana","eventoId":1,"cantidad":1,
                 "nombreAsistente":"Ana","correoAsistente":"a@b.cl"}"""}) {
            rabbit.send(colas.exchange(), colas.solicitudes(), MessageBuilder.withBody(cuerpo.getBytes()).build());
        }
        solicitudAceptada("ana", 1);
        procesar().andExpect(jsonPath("$.completadas").value(1)).andExpect(jsonPath("$.enviadasAErrores").value(3));
        mvc.perform(como("admin", "organizador", get("/bff/compras/errores")))
                .andExpect(jsonPath("$.mensajes[0].contenido").value("no es json"))
                .andExpect(jsonPath("$.mensajes[1].motivo", containsString("usuario")))
                .andExpect(jsonPath("$.mensajes[2].motivo", containsString("No existe la solicitud")));
        assertThat(EVENTOS.compras()).hasSize(1);
    }

    @Test
    @DisplayName("Dead Letter Exchange: un mensaje rechazado en la cola de solicitudes termina en la de errores")
    void rechazoPasaPorElDlx() throws Exception {
        solicitudAceptada("ana", 1);
        rabbit.execute(canal -> {
            canal.basicReject(canal.basicGet(colas.solicitudes(), false).getEnvelope().getDeliveryTag(), false);
            return null;
        });
        for (int i = 0; i < 50 && enCola(colas.errores()) == 0; i++) {
            Thread.sleep(100);
        }
        mvc.perform(como("admin", "organizador", get("/bff/compras/errores")))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.mensajes[0].motivo", containsString("Rechazado")));
    }

    @Test
    @DisplayName("Si la cola no recibe la solicitud, responde 503 y no queda pendiente")
    void colaNoDisponible() throws Exception {
        rabbitAdmin.removeBinding(enlaceSolicitudes);
        try {
            solicitar("ana", 1).andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.mensaje", containsString("RabbitMQ")));
        } finally {
            rabbitAdmin.declareBinding(enlaceSolicitudes);
        }
        assertThat(jdbc.sql("select estado from solicitudes_compra").query(String.class).list())
                .containsExactly("RECHAZADA");
    }

    @Test
    @DisplayName("Solicitud inválida: 400 con detalle, 404 si el evento no existe y 409 si ya no caben las entradas")
    void solicitudesInvalidas() throws Exception {
        mvc.perform(como("cliente", "ana", post("/bff/compras")).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detalles", hasSize(4)));
        mvc.perform(como("cliente", "ana", post("/bff/compras")).contentType(MediaType.APPLICATION_JSON).content("""
                        {"eventoId":9,"cantidad":1,"nombreAsistente":"Ana","correoAsistente":"a@b.cl"}"""))
                .andExpect(status().isNotFound());
        solicitar("ana", 11).andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensaje", containsString("disponibles 10")));
        mvc.perform(como("admin", "organizador", post("/bff/compras/procesar").param("maximo", "0")))
                .andExpect(status().isBadRequest());
        assertThat(enCola(colas.solicitudes())).isZero();
    }
}
