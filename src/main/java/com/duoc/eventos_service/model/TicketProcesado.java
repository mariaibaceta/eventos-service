package com.duoc.eventos_service.model;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Mensaje de la cola 1 ya consumido. Es una copia de los datos del ticket al momento de la operación, por eso no
 * tiene relaciones con las demás tablas. El id del mensaje es único: un mensaje reentregado no se guarda dos veces.
 */
@Entity
@Table(name = "tickets_cola", indexes = @Index(name = "idx_tickets_cola_ticket", columnList = "ticketId"))
public class TicketProcesado {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 36)
    private String mensajeId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private TipoOperacion operacion;

    @Column(nullable = false)
    private Long ticketId;

    @Column(nullable = false)
    private Long compraId;

    @Column(nullable = false)
    private Long eventoId;

    @Column(nullable = false, length = 120)
    private String evento;

    @Column(nullable = false, length = 40)
    private String usuario;

    @Column(nullable = false)
    private Integer cantidad;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal precioTotal;

    @Column(nullable = false, length = 12)
    private String estado;

    @Column(nullable = false)
    private Integer version;

    @Column(length = 200)
    private String s3Key;

    @Column(length = 64)
    private String checksumSha256;

    @Column(nullable = false)
    private LocalDateTime fechaOperacion;

    @Column(nullable = false)
    private LocalDateTime fechaProcesamiento;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getMensajeId() { return mensajeId; }
    public void setMensajeId(String mensajeId) { this.mensajeId = mensajeId; }

    public TipoOperacion getOperacion() { return operacion; }
    public void setOperacion(TipoOperacion operacion) { this.operacion = operacion; }

    public Long getTicketId() { return ticketId; }
    public void setTicketId(Long ticketId) { this.ticketId = ticketId; }

    public Long getCompraId() { return compraId; }
    public void setCompraId(Long compraId) { this.compraId = compraId; }

    public Long getEventoId() { return eventoId; }
    public void setEventoId(Long eventoId) { this.eventoId = eventoId; }

    public String getEvento() { return evento; }
    public void setEvento(String evento) { this.evento = evento; }

    public String getUsuario() { return usuario; }
    public void setUsuario(String usuario) { this.usuario = usuario; }

    public Integer getCantidad() { return cantidad; }
    public void setCantidad(Integer cantidad) { this.cantidad = cantidad; }

    public BigDecimal getPrecioTotal() { return precioTotal; }
    public void setPrecioTotal(BigDecimal precioTotal) { this.precioTotal = precioTotal; }

    public String getEstado() { return estado; }
    public void setEstado(String estado) { this.estado = estado; }

    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }

    public String getS3Key() { return s3Key; }
    public void setS3Key(String s3Key) { this.s3Key = s3Key; }

    public String getChecksumSha256() { return checksumSha256; }
    public void setChecksumSha256(String checksumSha256) { this.checksumSha256 = checksumSha256; }

    public LocalDateTime getFechaOperacion() { return fechaOperacion; }
    public void setFechaOperacion(LocalDateTime fechaOperacion) { this.fechaOperacion = fechaOperacion; }

    public LocalDateTime getFechaProcesamiento() { return fechaProcesamiento; }
    public void setFechaProcesamiento(LocalDateTime fecha) { this.fechaProcesamiento = fecha; }
}
