package com.duoc.eventos_service.seguridad;

import com.duoc.eventos_service.config.SecurityConfig;
import com.duoc.eventos_service.config.SeguridadProperties;
import com.duoc.eventos_service.dto.Validaciones;
import com.duoc.eventos_service.exception.PermisoDenegadoException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Propiedad de los datos: el admin opera sobre todo; el rol descarga solo obtiene sus propios tickets.
 * El usuario sale del claim configurado (JWT_USUARIO_CLAIM). Si es un correo, se usa la parte antes de '@'.
 */
@Component
public class ControlAcceso {

    private static final String ROL_ADMIN = "ROLE_" + SecurityConfig.ADMIN;

    private final String claimUsuario;

    public ControlAcceso(SeguridadProperties props) {
        this.claimUsuario = props.claimUsuario();
    }

    public boolean esAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream().anyMatch(a -> ROL_ADMIN.equals(a.getAuthority()));
    }

    /** Usuario del token, normalizado igual que en las compras (minúsculas). */
    public String usuarioDelToken() {
        if (!(SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken token)) {
            throw new PermisoDenegadoException("La solicitud no trae un token válido");
        }
        Object valor = token.getToken().getClaim(claimUsuario);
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

    /** 403 si quien no es admin intenta operar sobre una compra o un ticket de otro usuario. */
    public void validarPropietario(String usuarioRecurso) {
        if (!esAdmin() && !usuarioDelToken().equals(usuarioRecurso)) {
            throw new PermisoDenegadoException("No tiene permiso para operar sobre compras o tickets de otro usuario");
        }
    }

    /**
     * Filtro de usuario para consultas y descargas: el admin usa el que pide (o ninguno);
     * los demás, siempre el suyo, y 403 si pide el de otra persona.
     */
    public String filtroUsuario(String pedido) {
        if (esAdmin()) {
            return pedido;
        }
        String propio = usuarioDelToken();
        if (pedido != null && !pedido.equals(propio)) {
            throw new PermisoDenegadoException("Solo puede consultar sus propios tickets");
        }
        return propio;
    }
}
