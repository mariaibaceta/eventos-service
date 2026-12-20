package com.duoc.bff_service.solicitud;

public enum EstadoSolicitud {
    /** En la cola, sin procesar. */
    PENDIENTE,
    /** Se está registrando la compra. Si queda así, el proceso se interrumpió sin conocer el resultado. */
    PROCESANDO,
    /** La compra está registrada, pero falta el ticket. */
    COMPRADA,
    /** Compra registrada y ticket generado. */
    COMPLETADA,
    /** No se compró; el motivo queda guardado. */
    RECHAZADA
}
