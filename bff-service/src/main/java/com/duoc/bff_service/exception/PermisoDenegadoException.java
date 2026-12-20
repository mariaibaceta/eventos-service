package com.duoc.bff_service.exception;

/** 403: el token no identifica a un usuario que pueda operar. */
public class PermisoDenegadoException extends RuntimeException {
    public PermisoDenegadoException(String message) {
        super(message);
    }
}
