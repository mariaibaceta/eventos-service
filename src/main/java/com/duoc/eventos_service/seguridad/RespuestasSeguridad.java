package com.duoc.eventos_service.seguridad;

import com.duoc.eventos_service.dto.ErrorResponse;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 401 y 403 con el mismo formato JSON que el resto de los errores, más la cabecera WWW-Authenticate (RFC 6750).
 * La cabecera no incluye el detalle interno del rechazo ni la URL del backend; ese detalle queda solo en el log.
 */
@Component
public class RespuestasSeguridad implements AuthenticationEntryPoint, AccessDeniedHandler {

    private static final Logger LOG = LoggerFactory.getLogger(RespuestasSeguridad.class);

    private final JsonMapper json;

    public RespuestasSeguridad(JsonMapper json) {
        this.json = json;
    }

    @Override
    public void commence(HttpServletRequest req, HttpServletResponse res, AuthenticationException ex)
            throws IOException, ServletException {
        LOG.info("401 en {} {}: {}", req.getMethod(), req.getRequestURI(), ex.getMessage());
        boolean sinToken = req.getHeader(HttpHeaders.AUTHORIZATION) == null;
        res.setHeader(HttpHeaders.WWW_AUTHENTICATE, sinToken ? "Bearer" : "Bearer error=\"invalid_token\"");
        String mensaje = sinToken
                ? "Se requiere un token JWT (cabecera Authorization: Bearer <token>)"
                : "El token JWT no es válido, expiró o no corresponde a esta API";
        escribir(res, HttpStatus.UNAUTHORIZED, mensaje, req);
    }

    @Override
    public void handle(HttpServletRequest req, HttpServletResponse res, AccessDeniedException ex)
            throws IOException, ServletException {
        LOG.info("403 en {} {}", req.getMethod(), req.getRequestURI());
        res.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"insufficient_scope\"");
        escribir(res, HttpStatus.FORBIDDEN, "Su rol no tiene permiso para esta operación", req);
    }

    private void escribir(HttpServletResponse res, HttpStatus status, String mensaje, HttpServletRequest req)
            throws IOException {
        ErrorResponse cuerpo = new ErrorResponse(OffsetDateTime.now(), status.value(), status.getReasonPhrase(),
                mensaje, req.getRequestURI(), List.of());
        res.setStatus(status.value());
        res.setCharacterEncoding(StandardCharsets.UTF_8.name());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        json.writeValue(res.getOutputStream(), cuerpo);
    }
}
