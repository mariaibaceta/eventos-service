package com.duoc.bff_service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Autenticación, roles y datos que el BFF obtiene de eventos-service. */
class FrontendTest extends PruebaBase {

    private static final String EVENTO = """
            {"nombre":"Festival","fecha":"2027-03-20T20:00:00","lugar":"Viña del Mar","precio":25000,"capacidad":10}""";

    @Test
    @DisplayName("Sin token o con un token inválido: 401 en JSON; el health check es público")
    void sinTokenResponde401() throws Exception {
        for (MockHttpServletRequestBuilder req : List.of(get("/bff/perfil"), get("/bff/eventos"), post("/bff/compras"),
                post("/bff/compras/procesar"), get("/bff/tickets"))) {
            mvc.perform(req).andExpect(status().isUnauthorized())
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("Bearer")))
                    .andExpect(jsonPath("$.mensaje", containsString("token JWT")));
        }
        Instant hace2Horas = Instant.now().minusSeconds(7200);
        for (String token : List.of("no-es-un-jwt", tokenConOtraLlave(),
                firmar(c -> c.claim("roles", List.of("admin")).issuedAt(hace2Horas).expiresAt(hace2Horas.plusSeconds(600))),
                firmar(c -> c.claim("roles", List.of("admin")).issuer("https://otro-emisor.local/v2.0")),
                firmar(c -> c.claim("roles", List.of("admin")).audience(List.of("otra-api"))))) {
            mvc.perform(get("/bff/perfil").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    @DisplayName("El cliente no puede agregar eventos, procesar la cola ni ver los errores (403); sin rol, nada")
    void rolInsuficienteResponde403() throws Exception {
        for (MockHttpServletRequestBuilder req : List.of(
                post("/bff/eventos").contentType(MediaType.APPLICATION_JSON).content(EVENTO),
                post("/bff/compras/procesar"), get("/bff/compras/errores"))) {
            mvc.perform(como("cliente", "ana", req)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.mensaje", containsString("rol")));
        }
        mvc.perform(como(null, "ana", get("/bff/eventos"))).andExpect(status().isForbidden());
        mvc.perform(como("descarga", "ana", get("/bff/eventos"))).andExpect(status().isForbidden());
        mvc.perform(como("cliente", null, get("/bff/perfil"))).andExpect(status().isForbidden());
        assertThat(EVENTOS.autorizaciones()).isEmpty();
    }

    @Test
    @DisplayName("El perfil entrega el usuario y el rol del token")
    void perfil() throws Exception {
        mvc.perform(como("cliente", "Ana.Perez", get("/bff/perfil")))
                .andExpect(jsonPath("$.usuario").value("ana.perez")).andExpect(jsonPath("$.rol").value("cliente"));
        mvc.perform(como("admin", "organizador", get("/bff/perfil"))).andExpect(jsonPath("$.rol").value("admin"));
    }

    @Test
    @DisplayName("Eventos: lista y crea en eventos-service con el mismo token; sus errores llegan con detalle")
    void eventos() throws Exception {
        String token = token("admin", "organizador");
        mvc.perform(get("/bff/eventos").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].nombre").value("Festival"))
                .andExpect(jsonPath("$[0].precio").value(25000))
                .andExpect(jsonPath("$[0].entradasDisponibles").value(10));
        assertThat(EVENTOS.autorizaciones()).containsExactly(bearer(token));

        mvc.perform(como("admin", "organizador", post("/bff/eventos")).contentType(MediaType.APPLICATION_JSON)
                .content(EVENTO)).andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(1));
        mvc.perform(como("admin", "organizador", post("/bff/eventos")).contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detalles[0]", containsString("nombre")));
    }

    @Test
    @DisplayName("Tickets: lista sin datos internos y descarga el PDF con su nombre y checksum; uno ajeno da 403")
    void tickets() throws Exception {
        EVENTOS.tickets().put(100L, 501L);
        mvc.perform(como("cliente", "ana", get("/bff/tickets")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(501))
                .andExpect(jsonPath("$[0].rutaEfs").doesNotExist());
        mvc.perform(como("cliente", "ana", get("/bff/tickets/501/descargar")))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(content().string(FakeEventosService.PDF))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("ticket501.pdf")))
                .andExpect(header().string("X-Checksum-SHA256", "abc123"));
        mvc.perform(como("cliente", "ana", get("/bff/tickets/777/descargar")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.mensaje", containsString("otro usuario")));
    }

    @Test
    @DisplayName("Solicitudes: el cliente ve las suyas y el admin las ve todas")
    void solicitudesPropias() throws Exception {
        for (String usuario : List.of("ana", "beto")) {
            mvc.perform(como("cliente", usuario, post("/bff/compras")).contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"eventoId":1,"cantidad":1,"nombreAsistente":"X Y","correoAsistente":"x@y.cl"}"""))
                    .andExpect(status().isAccepted());
        }
        mvc.perform(como("cliente", "ana", get("/bff/compras")))
                .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].usuario").value("ana"));
        mvc.perform(como("admin", "organizador", get("/bff/compras"))).andExpect(jsonPath("$", hasSize(2)));
    }
}
