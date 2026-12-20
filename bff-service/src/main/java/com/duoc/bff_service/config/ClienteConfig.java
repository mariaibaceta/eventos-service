package com.duoc.bff_service.config;

import com.duoc.bff_service.seguridad.UsuarioActual;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;

@Configuration
public class ClienteConfig {

    /** Cliente HTTP de eventos-service. Reenvía el token de quien llama: el BFF no tiene credenciales propias. */
    @Bean
    RestClient eventosRestClient(RestClient.Builder builder, UsuarioActual usuario,
                                 @Value("${app.eventos.url}") String url,
                                 @Value("${app.eventos.espera-respuesta:8s}") Duration esperaRespuesta) {
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(3)).build());
        fabrica.setReadTimeout(esperaRespuesta);
        return builder.baseUrl(url).requestFactory(fabrica)
                .requestInterceptor((solicitud, cuerpo, ejecucion) -> {
                    solicitud.getHeaders().setBearerAuth(usuario.token());
                    return ejecucion.execute(solicitud, cuerpo);
                })
                .build();
    }

    /** Hora oficial de Chile para las fechas de las solicitudes. */
    @Bean
    Clock reloj(@Value("${app.zona-horaria:America/Santiago}") String zona) {
        return Clock.system(ZoneId.of(zona));
    }
}
