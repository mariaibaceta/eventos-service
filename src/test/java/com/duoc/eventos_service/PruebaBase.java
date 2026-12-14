package com.duoc.eventos_service;

import com.duoc.eventos_service.config.ColasProperties;
import com.duoc.eventos_service.config.SecurityConfig;
import com.duoc.eventos_service.config.SeguridadProperties;
import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@Import(PruebaBase.EntornoDePrueba.class)
public abstract class PruebaBase {

    /** Carpeta que simula el EFS; es una sola para todo el contexto de Spring compartido entre clases. */
    private static final Path efsTemporal = crearCarpeta();

    private static final AtomicInteger SECUENCIA = new AtomicInteger();

    /** Mismos valores que application-test.yaml. */
    protected static final String ISSUER = "https://identidad.pruebas.local/v2.0";
    protected static final String AUDIENCIA = "api-eventos-pruebas";

    /** Llave RSA generada en memoria: firma los tokens de prueba como lo haría Azure. */
    private static final KeyPair LLAVES = generarLlaves();
    private static final JwtEncoder FIRMADOR = firmador(LLAVES);

    @Autowired
    private WebApplicationContext contexto;

    /** Peticiones con token de admin (las pruebas funcionales heredadas de S3). */
    protected MockMvc mvc;

    /** Peticiones sin cabecera Authorization; cada prueba agrega el token que necesita. */
    protected MockMvc sinToken;

    @Autowired
    protected FakeS3Client s3;

    @Autowired
    protected RabbitAdmin rabbitAdmin;

    @Autowired
    protected ColasProperties colas;

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry registro) {
        registro.add("app.efs.base-path", () -> efsTemporal.toString());
    }

    @TestConfiguration
    static class EntornoDePrueba {
        /** Mismas versiones que en la nube: RDS for PostgreSQL 18 y el contenedor de RabbitMQ de la EC2. */
        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgreSQLContainer("postgres:18");
        }

        @Bean
        @ServiceConnection
        RabbitMQContainer rabbitmq() {
            return new RabbitMQContainer("rabbitmq:4.4.1-management");
        }

        @Bean
        @Primary
        FakeS3Client fakeS3Client() {
            return new FakeS3Client();
        }

        /** Valida con la llave pública de prueba en lugar del JWKS de Azure, pero con las mismas reglas. */
        @Bean
        @Primary
        JwtDecoder jwtDecoderDePrueba(SeguridadProperties props) {
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) LLAVES.getPublic()).build();
            decoder.setJwtValidator(SecurityConfig.validador(props.issuer(), props.audiencias()));
            return decoder;
        }
    }

    @BeforeEach
    void preparar() {
        s3.reiniciar();
        rabbitAdmin.initialize();
        rabbitAdmin.purgeQueue(colas.cola1());
        rabbitAdmin.purgeQueue(colas.cola2());
        sinToken = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();
        mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity())
                .defaultRequest(get("/").header(HttpHeaders.AUTHORIZATION, bearer(token("admin", "organizador"))))
                .build();
    }

    /** Agrega a la petición un token con el rol descarga y el usuario indicado. */
    protected static MockHttpServletRequestBuilder comoDescarga(MockHttpServletRequestBuilder req, String usuario) {
        return req.header(HttpHeaders.AUTHORIZATION, bearer(token("descarga", usuario)));
    }

    protected static String bearer(String token) {
        return "Bearer " + token;
    }

    /** Token válido con el rol y el usuario indicados (null = sin ese claim). */
    protected static String token(String rol, String usuario) {
        return firmar(c -> {
            if (rol != null) {
                c.claim("roles", List.of(rol));
            }
            if (usuario != null) {
                c.claim("preferred_username", usuario + "@pruebas.cl");
            }
        });
    }

    /** Token con issuer, audiencia y vigencia correctos; 'ajustes' permite alterarlos para probar rechazos. */
    protected static String firmar(Consumer<JwtClaimsSet.Builder> ajustes) {
        Instant ahora = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder().issuer(ISSUER).audience(List.of(AUDIENCIA))
                .subject("sujeto-prueba").issuedAt(ahora).expiresAt(ahora.plusSeconds(600));
        ajustes.accept(claims);
        return FIRMADOR.encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).build(),
                claims.build())).getTokenValue();
    }

    /** Token firmado con otra llave (no la de confianza): debe rechazarse. */
    protected static String tokenConOtraLlave() {
        Instant ahora = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(ISSUER).audience(List.of(AUDIENCIA))
                .claim("roles", List.of("admin")).issuedAt(ahora).expiresAt(ahora.plusSeconds(600)).build();
        return firmador(generarLlaves()).encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).build(), claims)).getTokenValue();
    }

    private static KeyPair generarLlaves() {
        try {
            KeyPairGenerator generador = KeyPairGenerator.getInstance("RSA");
            generador.initialize(2048);
            return generador.generateKeyPair();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JwtEncoder firmador(KeyPair llaves) {
        RSAKey jwk = new RSAKey.Builder((RSAPublicKey) llaves.getPublic())
                .privateKey((RSAPrivateKey) llaves.getPrivate()).keyID("prueba").build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwk)));
    }

    private static Path crearCarpeta() {
        try {
            return java.nio.file.Files.createTempDirectory("efs-pruebas-");
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    protected static Path efs() {
        return efsTemporal;
    }

    /** Usuario único por prueba, para que los datos de una prueba no afecten a otra. */
    protected static String usuarioNuevo(String base) {
        return base + SECUENCIA.incrementAndGet();
    }

    protected long crearEvento(String nombre, String precio, int capacidad) throws Exception {
        String json = """
                {"nombre":"%s","fecha":"2026-12-12T21:00:00","lugar":"Movistar Arena","precio":%s,"capacidad":%d}
                """.formatted(nombre, precio, capacidad);
        String r = mvc.perform(post("/api/eventos").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(r, "$.id")).longValue();
    }

    protected long crearCompra(long eventoId, String usuario, int cantidad) throws Exception {
        String json = """
                {"eventoId":%d,"usuario":"%s","cantidad":%d}""".formatted(eventoId, usuario, cantidad);
        String r = mvc.perform(post("/api/compras").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(r, "$.id")).longValue();
    }

    protected String generarTicket(long compraId) throws Exception {
        String json = """
                {"compraId":%d,"nombreAsistente":"Ana Pérez","correoAsistente":"ana@correo.cl"}""".formatted(compraId);
        return mvc.perform(post("/api/tickets").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    }

    protected static String textoPdf(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(doc);
        }
    }

    protected static long id(String json) {
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }
}
