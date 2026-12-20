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

/** Autenticación (401), autorización por rol (403) y propiedad de los tickets (403 sobre los ajenos). */
class SeguridadTest extends PruebaBase {

    private static MockHttpServletRequestBuilder conToken(MockHttpServletRequestBuilder req, String token) {
        return req.header(HttpHeaders.AUTHORIZATION, bearer(token));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder req) {
        return req.contentType(MediaType.APPLICATION_JSON).content("{}");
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
    @DisplayName("Rol cliente: ve los eventos y ve y descarga lo suyo; cualquier otro endpoint da 403")
    void clienteSoloConsultaYDescarga() throws Exception {
        long evento = crearEvento("Permisos cliente", "1000", 10);
        String usuario = usuarioNuevo("cli");
        long compra = crearCompra(evento, usuario, 1);
        long ticket = id(generarTicket(compra));

        for (MockHttpServletRequestBuilder req : List.of(get("/api/eventos"), get("/api/eventos/" + evento),
                get("/api/compras/" + compra), get("/api/compras/" + compra + "/resumen"),
                get("/api/resumen/descargar/" + compra), get("/api/tickets/" + ticket), get("/api/tickets/historial"),
                get("/api/tickets/" + ticket + "/descargar"),
                get("/api/tickets/descargar").param("usuario", usuario),
                get("/api/tickets/descargar").param("eventoId", String.valueOf(evento)))) {
            sinToken.perform(comoCliente(req, usuario)).andExpect(status().isOk());
        }

        String bucket = "/s3/" + FakeS3Client.BUCKET;
        for (MockHttpServletRequestBuilder req : List.of(
                json(post("/api/eventos")), get("/api/eventos/" + evento + "/estadisticas"),
                get("/api/eventos/estadisticas"), json(post("/api/compras")),
                json(post("/api/tickets")), post("/api/tickets/" + ticket + "/subir"),
                json(put("/api/tickets/" + ticket)), delete("/api/tickets/" + ticket),
                get(bucket + "/objects"), get(bucket + "/object").param("key", "a.txt"),
                post(bucket + "/object"), put(bucket + "/object"), delete(bucket + "/object"),
                post("/api/cola/procesar"), get("/api/cola/errores"))) {
            sinToken.perform(comoCliente(req, usuario))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.mensaje", containsString("rol")));
        }
        // El rol de la versión anterior ya no da acceso
        sinToken.perform(conToken(get("/api/tickets/" + ticket + "/descargar"), token("descarga", usuario)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Rol admin: descarga tickets de cualquier usuario; el rol se acepta como texto")
    void adminDescargaTickets() throws Exception {
        long evento = crearEvento("Descarga admin", "1000", 10);
        String usuario = usuarioNuevo("cli");
        String ticket = generarTicket(crearCompra(evento, usuario, 1));
        String clave = com.jayway.jsonpath.JsonPath.read(ticket, "$.s3Key");

        mvc.perform(get("/api/tickets/" + id(ticket) + "/descargar")).andExpect(status().isOk());
        mvc.perform(get("/api/tickets/descargar").param("usuario", usuario)).andExpect(status().isOk());
        mvc.perform(get("/s3/" + FakeS3Client.BUCKET + "/object").param("key", clave)).andExpect(status().isOk());
        sinToken.perform(conToken(get("/api/eventos/estadisticas"), firmar(c -> c.claim("roles", "Admin"))))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Rol cliente sobre compras o tickets de otro usuario: 403; por evento recibe solo los suyos")
    void clienteSoloLoPropio() throws Exception {
        long evento = crearEvento("Ajeno", "5000", 50);
        String duena = usuarioNuevo("duena");
        String otro = usuarioNuevo("otro");
        long compraAjena = crearCompra(evento, duena, 1);
        long ticketAjeno = id(generarTicket(compraAjena));
        generarTicket(crearCompra(evento, otro, 1));

        sinToken.perform(comoCliente(get("/api/tickets/" + ticketAjeno + "/descargar"), otro))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.mensaje", containsString("otro usuario")));
        sinToken.perform(comoCliente(get("/api/tickets/" + ticketAjeno), otro)).andExpect(status().isForbidden());
        sinToken.perform(comoCliente(get("/api/compras/" + compraAjena), otro)).andExpect(status().isForbidden());
        sinToken.perform(comoCliente(get("/api/compras/" + compraAjena + "/resumen"), otro))
                .andExpect(status().isForbidden());
        sinToken.perform(comoCliente(get("/api/tickets/historial").param("usuario", duena), otro))
                .andExpect(status().isForbidden());
        sinToken.perform(comoCliente(get("/api/tickets/historial"), otro))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.tickets[0].usuario").value(otro));
        sinToken.perform(comoCliente(get("/api/tickets/descargar").param("usuario", duena), otro))
                .andExpect(status().isForbidden());
        sinToken.perform(comoCliente(get("/api/tickets/descargar").param("eventoId", String.valueOf(evento)), otro))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("_" + otro)));
        // Un token sin el claim de usuario no puede descargar
        sinToken.perform(comoCliente(get("/api/tickets/" + ticketAjeno + "/descargar"), null))
                .andExpect(status().isForbidden());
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
