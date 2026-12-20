package com.duoc.eventos_service.config;

import com.duoc.eventos_service.seguridad.RespuestasSeguridad;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Todas las rutas exigen un JWT válido de Azure (firma, issuer, audiencia y vigencia), salvo el health check.
 * El rol llega en un claim configurable y se transforma en ROLE_admin o ROLE_cliente:
 * admin puede usar todo; cliente consulta los eventos y ve y descarga sus compras y tickets.
 * Las compras del cliente entran por la cola del BFF; aquí las registra el admin al procesarla.
 * La propiedad de los datos (el cliente solo obtiene los suyos) se valida en ControlAcceso.
 */
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(SeguridadProperties.class)
public class SecurityConfig {

    public static final String ADMIN = "admin";
    public static final String CLIENTE = "cliente";

    @Bean
    SecurityFilterChain cadenaSeguridad(HttpSecurity http, SeguridadProperties props, RespuestasSeguridad respuestas)
            throws Exception {
        http.csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .logout(l -> l.disable())
                .authorizeHttpRequests(rutas -> rutas
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/eventos/estadisticas", "/api/eventos/*/estadisticas")
                        .hasRole(ADMIN)
                        .requestMatchers(HttpMethod.GET, "/api/eventos", "/api/eventos/*", "/api/compras/*",
                                "/api/compras/*/resumen", "/api/resumen/descargar/*", "/api/tickets/*",
                                "/api/tickets/*/descargar")
                        .hasAnyRole(ADMIN, CLIENTE)
                        .anyRequest().hasRole(ADMIN))
                .oauth2ResourceServer(o -> o
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(conversor(props.claimRol())))
                        .authenticationEntryPoint(respuestas)
                        .accessDeniedHandler(respuestas))
                .exceptionHandling(e -> e.authenticationEntryPoint(respuestas).accessDeniedHandler(respuestas));
        return http.build();
    }

    /** Decodificador con las llaves públicas de Azure (JWKS) y las validaciones de issuer, audiencia y vigencia. */
    @Bean
    JwtDecoder jwtDecoder(SeguridadProperties props) {
        props.validar();
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(props.jwkSetUri()).build();
        decoder.setJwtValidator(validador(props.issuer(), props.audiencias()));
        return decoder;
    }

    /** iss debe ser idéntico al configurado, aud debe incluir una audiencia aceptada y el token no debe estar vencido. */
    public static OAuth2TokenValidator<Jwt> validador(String issuer, List<String> audiencias) {
        OAuth2TokenValidator<Jwt> audiencia = new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                aud -> aud != null && aud.stream().anyMatch(audiencias::contains));
        return new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer), audiencia);
    }

    static JwtAuthenticationConverter conversor(String claimRol) {
        JwtAuthenticationConverter conversor = new JwtAuthenticationConverter();
        conversor.setJwtGrantedAuthoritiesConverter(jwt -> roles(jwt.getClaim(claimRol)));
        return conversor;
    }

    /** Acepta el rol como texto ("admin") o como lista (["admin"]), sin distinguir mayúsculas. */
    static Collection<GrantedAuthority> roles(Object valor) {
        Stream<String> valores = switch (valor) {
            case null -> Stream.empty();
            case Collection<?> lista -> lista.stream().map(String::valueOf);
            case String texto -> Arrays.stream(texto.split("[\\s,]+"));
            default -> Stream.of(String.valueOf(valor));
        };
        return valores.map(String::trim).filter(v -> !v.isEmpty())
                .map(v -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + v.toLowerCase(Locale.ROOT)))
                .distinct().toList();
    }
}
