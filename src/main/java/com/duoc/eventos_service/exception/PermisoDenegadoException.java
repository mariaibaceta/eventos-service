package com.duoc.eventos_service.exception;

/** 403: el usuario del token no puede operar sobre ese recurso (pertenece a otro usuario). */
public class PermisoDenegadoException extends RuntimeException {
    public PermisoDenegadoException(String message) {
        super(message);
    }
}
