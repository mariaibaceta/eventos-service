package com.duoc.bff_service.solicitud;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Estado de cada solicitud en la tabla solicitudes_compra. Evita comprar dos veces cuando RabbitMQ reentrega un
 * mensaje: solo una solicitud PENDIENTE puede pasar a PROCESANDO, y ese cambio lo decide la base de datos.
 */
@Repository
public class SolicitudRepository {

    private static final int LARGO_MOTIVO = 500;

    private final JdbcClient jdbc;
    private final Clock reloj;

    public SolicitudRepository(JdbcClient jdbc, Clock reloj) {
        this.jdbc = jdbc;
        this.reloj = reloj;
    }

    public void crear(SolicitudCompra s) {
        jdbc.sql("""
                insert into solicitudes_compra (id, usuario, evento_id, evento, cantidad, precio_unitario,
                    precio_total, estado, fecha_solicitud)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(s.id(), s.usuario(), s.eventoId(), s.evento(), s.cantidad(), s.precioUnitario(),
                        s.precioTotal(), s.estado().name(), s.fechaSolicitud())
                .update();
    }

    public Optional<SolicitudCompra> buscar(String id) {
        return jdbc.sql("select * from solicitudes_compra where id = ?").param(id)
                .query(SolicitudCompra.class).optional();
    }

    /** Las más recientes primero; usuario null las trae todas. */
    public List<SolicitudCompra> listar(String usuario) {
        return jdbc.sql("""
                select * from solicitudes_compra
                where cast(:usuario as varchar) is null or usuario = :usuario
                order by fecha_solicitud desc, id limit 100""")
                .param("usuario", usuario).query(SolicitudCompra.class).list();
    }

    /** Devuelve false si otro proceso ya tomó la solicitud. */
    public boolean tomar(String id) {
        return jdbc.sql("update solicitudes_compra set estado = 'PROCESANDO' where id = ? and estado = 'PENDIENTE'")
                .param(id).update() == 1;
    }

    /** La compra no llegó a intentarse: la solicitud vuelve a esperar en la cola. */
    public void devolver(String id) {
        jdbc.sql("update solicitudes_compra set estado = 'PENDIENTE' where id = ? and estado = 'PROCESANDO'")
                .param(id).update();
    }

    public void comprada(String id, Long compraId) {
        jdbc.sql("update solicitudes_compra set estado = 'COMPRADA', compra_id = ? where id = ?")
                .params(compraId, id).update();
    }

    public void completada(String id, Long ticketId) {
        jdbc.sql("""
                update solicitudes_compra set estado = 'COMPLETADA', ticket_id = ?, motivo = null, fecha_proceso = ?
                where id = ?""").params(ticketId, ahora(), id).update();
    }

    public void rechazada(String id, String motivo) {
        cerrar(id, EstadoSolicitud.RECHAZADA, motivo);
    }

    /** La compra existe, pero su ticket no: queda COMPRADA con el motivo, para no volver a cobrarla. */
    public void sinTicket(String id, String motivo) {
        cerrar(id, EstadoSolicitud.COMPRADA, motivo);
    }

    private void cerrar(String id, EstadoSolicitud estado, String motivo) {
        jdbc.sql("update solicitudes_compra set estado = ?, motivo = ?, fecha_proceso = ? where id = ?")
                .params(estado.name(), motivo.substring(0, Math.min(motivo.length(), LARGO_MOTIVO)), ahora(), id)
                .update();
    }

    private LocalDateTime ahora() {
        return LocalDateTime.now(reloj).withNano(0);
    }
}
