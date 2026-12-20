package com.duoc.bff_service.seguridad;

import com.duoc.bff_service.config.SecurityConfig;
import com.duoc.bff_service.config.SeguridadProperties;
import com.duoc.bff_service.dto.Validaciones;
import com.duoc.bff_service.exception.PermisoDenegadoException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.Locale;

/** Datos de quien llama, tomados siempre del token y nunca del cuerpo de la solicitud. */
@Component
public class UsuarioActual {

    private final String claimUsuario;

    public UsuarioActual(SeguridadProperties props) {
        this.claimUsuario = props.claimUsuario();
    }

    public String token() {
        return autenticacion().getToken().getTokenValue();
    }

    public boolean esAdmin() {
        return autenticacion().getAuthorities().stream()
                .anyMatch(a -> ("ROLE_" + SecurityConfig.ADMIN).equals(a.getAuthority()));
    }

    /** Nombre de usuario en minúsculas. Si el claim es un correo, se usa la parte antes de '@'. */
    public String nombre() {
        Object valor = autenticacion().getToken().getClaim(claimUsuario);
        String usuario = valor == null ? "" : valor.toString().trim().toLowerCase(Locale.ROOT);
        int arroba = usuario.indexOf('@');
        if (arroba > 0) {
            usuario = usuario.substring(0, arroba);
        }
        if (!usuario.matches(Validaciones.USUARIO)) {
            throw new PermisoDenegadoException("El token no trae un nombre de usuario válido");
        }
        return usuario;
    }

    private static JwtAuthenticationToken autenticacion() {
        if (SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken token) {
            return token;
        }
        throw new PermisoDenegadoException("La solicitud no trae un token válido");
    }
}
