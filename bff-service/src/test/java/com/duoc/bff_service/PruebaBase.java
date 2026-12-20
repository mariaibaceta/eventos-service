package com.duoc.bff_service;

import com.duoc.bff_service.config.ColasProperties;
import com.duoc.bff_service.config.SecurityConfig;
import com.duoc.bff_service.config.SeguridadProperties;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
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
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.jdbc.core.simple.JdbcClient;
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

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

@SpringBootTest
@ActiveProfiles("test")
@Import(PruebaBase.EntornoDePrueba.class)
public abstract class PruebaBase {

    /** Mismos valores que application-test.yaml. */
    protected static final String ISSUER = "https://identidad.pruebas.local/v2.0";
    protected static final String AUDIENCIA = "api-eventos-pruebas";

    /** Llave RSA generada en memoria: firma los tokens de prueba como lo haría Azure. */
    private static final KeyPair LLAVES = generarLlaves();
    private static final JwtEncoder FIRMADOR = firmador(LLAVES);

    /** eventos-service simulado: responde por HTTP como el real y registra lo que recibe. */
    protected static final FakeEventosService EVENTOS = new FakeEventosService();

    @Autowired
    private WebApplicationContext contexto;

    /** Cada prueba agrega el token que necesita con como(). */
    protected MockMvc mvc;

    @Autowired
    protected RabbitAdmin rabbitAdmin;

    @Autowired
    protected ColasProperties colas;

    @Autowired
    protected JdbcClient jdbc;

    @DynamicPropertySource
    static void propiedades(DynamicPropertyRegistry registro) {
        registro.add("app.eventos.url", EVENTOS::url);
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
        EVENTOS.reiniciar();
        rabbitAdmin.initialize();
        rabbitAdmin.purgeQueue(colas.solicitudes());
        rabbitAdmin.purgeQueue(colas.errores());
        jdbc.sql("delete from solicitudes_compra").update();
        mvc = MockMvcBuilders.webAppContextSetup(contexto).apply(springSecurity()).build();
    }

    /** Agrega a la petición un token con el rol y el usuario indicados. */
    protected static MockHttpServletRequestBuilder como(String rol, String usuario, MockHttpServletRequestBuilder req) {
        return req.header(HttpHeaders.AUTHORIZATION, bearer(token(rol, usuario)));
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
}
