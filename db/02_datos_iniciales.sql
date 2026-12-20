-- Eventos de ejemplo. Cada uno se agrega solo si no existe otro con el mismo nombre y fecha.
insert into eventos (nombre, fecha, lugar, precio, capacidad)
select n.nombre, n.fecha, n.lugar, n.precio, n.capacidad
from (values
    ('Noche de Jazz en el Puerto', timestamp '2027-01-16 21:00:00', 'Teatro Municipal, Valparaíso',    18000.00, 300),
    ('Feria Gastronómica del Sur', timestamp '2027-02-06 12:00:00', 'Parque Saval, Valdivia',           8000.00, 1500),
    ('Encuentro de Danza Andina',  timestamp '2027-04-10 19:30:00', 'Centro Cultural, Antofagasta',    12000.00, 450)
) as n (nombre, fecha, lugar, precio, capacidad)
where not exists (select 1 from eventos e where e.nombre = n.nombre and e.fecha = n.fecha);
