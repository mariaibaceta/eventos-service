package com.duoc.bff_service.dto;

/** Usuario y rol del token; el frontend los usa para decidir qué mostrar. */
public record Perfil(String usuario, String rol) {
}
