package com.duoc.eventos_service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Autenticación (401), autorización por rol (403) y propiedad de compras y tickets (403 sobre recursos ajenos). */
class SeguridadTest extends PruebaBase {

    private static MockHttpServletRequestBuilder conToken(MockHttpServletRequestBuilder req, String token) {
        return req.header(HttpHeaders.AUTHORIZATION, bearer(token));
    }

    private static String compraJson(long evento, String usuario) {
        return "{\"eventoId\":%d,\"usuario\":\"%s\",\"cantidad\":1}".formatted(evento, usuario);
    }

    @Test
    @DisplayName("Sin token: 401 en JSON con WWW-Authenticate; el health check sigue público")
    void sinTokenResponde401() throws Exception {
        for (MockHttpServletRequestBuilder req : List.of(get("/api/eventos"), get("/api/tickets/1"),
                post("/api/tickets"), delete("/api/tickets/1"), get("/s3/" + FakeS3Client.BUCKET + "/objects"),
                get("/api/eventos/estadisticas"))) {
            sinToken.perform(req)
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("Bearer")))
                    .andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.mensaje", containsString("token JWT")));
        }
        sinToken.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    @DisplayName("Token inválido, de otra llave, vencido, de otro issuer o de otra audiencia: 401")
    void tokensRechazados() throws Exception {
        Instant hace2Horas = Instant.now().minusSeconds(7200);
        List<String> invalidos = List.of(
                "no-es-un-jwt",
                tokenConOtraLlave(),
                firmar(c -> c.claim("roles", List.of("admin")).issuedAt(hace2Horas).expiresAt(hace2Horas.plusSeconds(600))),
                firmar(c -> c.claim("roles", List.of("admin")).issuer("https://otro-emisor.local/v2.0")),
                firmar(c -> c.claim("roles", List.of("admin")).audience(List.of("otra-api"))));
        for (String token : invalidos) {
            sinToken.perform(conToken(get("/api/eventos"), token))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.mensaje", containsString("no es válido")));
        }
    }

    @Test
    @DisplayName("Token válido sin rol o con un rol desconocido: 403")
    void sinRolResponde403() throws Exception {
        for (String token : List.of(token(null, "anon1"), token("invitado", "anon1"))) {
            sinToken.perform(conToken(get("/api/eventos"), token))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value(403))
                    .andExpect(jsonPath("$.mensaje", containsString("rol")));
        }
    }

    @Test
    @DisplayName("Cliente en operaciones de admin (crear evento, estadísticas, eliminar ticket, /s3): 403")
    void clienteEnOperacionesDeAdmin() throws Exception {
        long evento = crearEvento("Solo admin", "1000", 10);
        String usuario = usuarioNuevo("cli");
        long ticket = id(generarTicket(crearCompra(evento, usuario, 1)));
        String cliente = token("cliente", usuario);

        sinToken.perform(conToken(post("/api/eventos").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"X\",\"fecha\":\"2027-01-01T20:00:00\",\"precio\":1,\"capacidad\":1}"),
                cliente)).andExpect(status().isForbidden());
        sinToken.perform(conToken(get("/api/eventos/" + evento + "/estadisticas"), cliente))
                .andExpect(status().isForbidden());
        sinToken.perform(conToken(get("/api/eventos/estadisticas"), cliente)).andExpect(status().isForbidden());
        sinToken.perform(conToken(delete("/api/tickets/" + ticket), cliente)).andExpect(status().isForbidden());
        sinToken.perform(conToken(get("/s3/" + FakeS3Client.BUCKET + "/objects"), cliente))
                .andExpect(status().isForbidden());

        // El rol se acepta como texto y sin distinguir mayúsculas
        sinToken.perform(conToken(get("/api/eventos/estadisticas"),
                firmar(c -> c.claim("roles", "Admin")))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Cliente: compra, genera, sube, ve, descarga y modifica sus propios tickets (200/201)")
    void clienteOperaSobreLoPropio() throws Exception {
        long evento = crearEvento("Propio", "5000", 50);
        String usuario = usuarioNuevo("propia");
        String cliente = token("cliente", usuario);

        sinToken.perform(conToken(get("/api/eventos"), cliente)).andExpect(status().isOk());
        String compra = sinToken.perform(conToken(post("/api/compras").contentType(MediaType.APPLICATION_JSON)
                        .content(compraJson(evento, usuario.toUpperCase())), cliente))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long compraId = id(compra);
        sinToken.perform(conToken(get("/api/compras/" + compraId), cliente)).andExpect(status().isOk());
        sinToken.perform(conToken(get("/api/compras/" + compraId + "/resumen"), cliente)).andExpect(status().isOk());

        String ticket = sinToken.perform(conToken(post("/api/tickets").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"compraId\":%d,\"nombreAsistente\":\"Cli\",\"correoAsistente\":\"c@x.cl\"}"
                                .formatted(compraId)), cliente))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long ticketId = id(ticket);
        sinToken.perform(conToken(get("/api/tickets/" + ticketId), cliente)).andExpect(status().isOk());
        sinToken.perform(conToken(post("/api/tickets/" + ticketId + "/subir"), cliente)).andExpect(status().isOk());
        sinToken.perform(conToken(get("/api/tickets/" + ticketId + "/descargar"), cliente))
                .andExpect(status().isOk());
        sinToken.perform(conToken(put("/api/tickets/" + ticketId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombreAsistente\":\"Cli Dos\"}"), cliente)).andExpect(status().isOk());
        sinToken.perform(conToken(get("/api/tickets/descargar").param("usuario", usuario), cliente))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Cliente sobre compras o tickets de otro usuario: 403")
    void clienteSobreRecursoAjeno() throws Exception {
        long evento = crearEvento("Ajeno", "5000", 50);
        String duena = usuarioNuevo("duena");
        long compraAjena = crearCompra(evento, duena, 1);
        long ticketAjeno = id(generarTicket(compraAjena));
        String intruso = usuarioNuevo("intruso");
        String cliente = token("cliente", intruso);

        sinToken.perform(conToken(post("/api/compras").contentType(MediaType.APPLICATION_JSON)
                .content(compraJson(evento, duena)), cliente)).andExpect(status().isForbidden());
        sinToken.perform(conToken(get("/api/compras/" + compraAjena), cliente)).andExpect(status().isForbidden());
        sinToken.perform(conToken(get("/api/resumen/descargar/" + compraAjena), cliente))
                .andExpect(status().isForbidden());
        sinToken.perform(conToken(post("/api/tickets").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"compraId\":%d,\"nombreAsistente\":\"X\",\"correoAsistente\":\"x@x.cl\"}"
                                .formatted(compraAjena)), cliente))
                .andExpect(status().isForbidden());
        sinToken.perform(conToken(get("/api/tickets/" + ticketAjeno), cliente))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.mensaje", containsString("otro usuario")));
        sinToken.perform(conToken(get("/api/tickets/" + ticketAjeno + "/descargar"), cliente))
                .andExpect(status().isForbidden());
        sinToken.perform(conToken(post("/api/tickets/" + ticketAjeno + "/subir"), cliente))
                .andExpect(status().isForbidden());
        sinToken.perform(conToken(put("/api/tickets/" + ticketAjeno).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombreAsistente\":\"Hack\"}"), cliente)).andExpect(status().isForbidden());
        sinToken.perform(conToken(get("/api/tickets/descargar").param("usuario", duena), cliente))
                .andExpect(status().isForbidden());
        sinToken.perform(conToken(get("/api/tickets/historial").param("usuario", duena), cliente))
                .andExpect(status().isForbidden());

        // Un token de cliente sin el claim de usuario no puede operar sobre compras
        sinToken.perform(conToken(post("/api/compras").contentType(MediaType.APPLICATION_JSON)
                .content(compraJson(evento, intruso)), token("cliente", null))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Cliente: historial y ZIP por evento muestran solo lo suyo; el admin ve todo")
    void clienteVeSoloLoSuyo() throws Exception {
        long evento = crearEvento("Filtrado", "1000", 50);
        String uno = usuarioNuevo("uno");
        String dos = usuarioNuevo("dos");
        generarTicket(crearCompra(evento, uno, 1));
        generarTicket(crearCompra(evento, dos, 1));
        generarTicket(crearCompra(evento, dos, 2));
        String cliente = token("cliente", uno);

        sinToken.perform(conToken(get("/api/tickets/historial"), cliente))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.filtros.usuario").value(uno))
                .andExpect(jsonPath("$.tickets[*].usuario", everyItem(is(uno))));
        sinToken.perform(conToken(get("/api/tickets/descargar").param("eventoId", String.valueOf(evento)), cliente))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("_" + uno)));
        mvc.perform(get("/api/tickets/historial").param("eventoId", String.valueOf(evento)))
                .andExpect(jsonPath("$.total").value(3));
    }

    @Test
    @DisplayName("/s3/{bucket}: el admin solo puede operar sobre el bucket configurado (otro bucket: 404)")
    void s3SoloBucketConfigurado() throws Exception {
        MockMultipartFile archivo = new MockMultipartFile("file", "a.txt", "text/plain", "x".getBytes());
        mvc.perform(multipart("/s3/otro-bucket/object").file(archivo).param("key", "a.txt"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.mensaje", not(containsString("otro-bucket"))));
        mvc.perform(delete("/s3/otro-bucket/object").param("key", "a.txt")).andExpect(status().isNotFound());
        mvc.perform(get("/s3/" + FakeS3Client.BUCKET + "/objects")).andExpect(status().isOk());
    }
}
