-- Solicitudes de compra del BFF. El id es el mismo del mensaje en RabbitMQ: si el mensaje se reentrega, el estado
-- guardado aquí evita registrar la compra dos veces.
create table if not exists solicitudes_compra (
    id              varchar(36)    primary key,
    usuario         varchar(40)    not null,
    evento_id       bigint         not null,
    evento          varchar(120)   not null,
    cantidad        integer        not null,
    precio_unitario numeric(12, 2) not null,
    precio_total    numeric(14, 2) not null,
    estado          varchar(12)    not null
        check (estado in ('PENDIENTE', 'PROCESANDO', 'COMPRADA', 'COMPLETADA', 'RECHAZADA')),
    compra_id       bigint,
    ticket_id       bigint,
    motivo          varchar(500),
    fecha_solicitud timestamp      not null,
    fecha_proceso   timestamp
);
create index if not exists idx_solicitudes_compra_usuario on solicitudes_compra (usuario);
