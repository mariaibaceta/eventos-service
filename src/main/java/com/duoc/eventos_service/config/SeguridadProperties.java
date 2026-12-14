package com.duoc.eventos_service.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Datos del proveedor de identidad (Azure). Llegan por variables de entorno; ninguno se guarda en el repositorio.
 *
 * @param issuer       valor exacto del claim 'iss' de los tokens (JWT_ISSUER_URI)
 * @param jwkSetUri    URL con las llaves públicas que firman los tokens (JWT_JWK_SET_URI)
 * @param audiencias   valores aceptados en el claim 'aud', separados por coma (JWT_AUDIENCE)
 * @param claimRol     claim que trae el rol: admin o descarga (JWT_ROL_CLAIM)
 * @param claimUsuario claim que identifica al usuario dueño de compras y tickets (JWT_USUARIO_CLAIM)
 */
@ConfigurationProperties("app.seguridad")
public record SeguridadProperties(String issuer, String jwkSetUri, List<String> audiencias, String claimRol,
                                  String claimUsuario) {

    public SeguridadProperties {
        audiencias = audiencias == null ? List.of()
                : audiencias.stream().map(String::trim).filter(a -> !a.isEmpty()).toList();
    }

    /** Sin estos datos la aplicación no arranca: es preferible fallar a quedar sin validar los tokens. */
    void validar() {
        List<String> faltantes = new ArrayList<>();
        if (vacio(issuer)) faltantes.add("JWT_ISSUER_URI");
        if (vacio(jwkSetUri)) faltantes.add("JWT_JWK_SET_URI");
        if (audiencias.isEmpty()) faltantes.add("JWT_AUDIENCE");
        if (vacio(claimRol)) faltantes.add("JWT_ROL_CLAIM");
        if (vacio(claimUsuario)) faltantes.add("JWT_USUARIO_CLAIM");
        if (!faltantes.isEmpty()) {
            throw new IllegalStateException("Faltan variables de entorno de seguridad: " + String.join(", ", faltantes));
        }
    }

    private static boolean vacio(String valor) {
        return valor == null || valor.isBlank();
    }
}
