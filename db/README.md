# Scripts de la base de datos

La base del proyecto es **Amazon RDS for PostgreSQL 18** (base `eventos`). La usan los dos microservicios.

| Script | Contenido |
|---|---|
| [`01_esquema.sql`](01_esquema.sql) | Tablas, llaves, restricciones e índices |
| [`02_datos_iniciales.sql`](02_datos_iniciales.sql) | Eventos de ejemplo |

Ambos se pueden ejecutar más de una vez sin duplicar nada.

## Tablas

```mermaid
erDiagram
    eventos ||--o{ compras : "tiene"
    compras ||--o{ tickets : "emite"
    tickets ||..o{ tickets_cola : "mensajes de tickets.cola1"
    solicitudes_compra |o..o| compras : "origina"
```

| Tabla | Microservicio | Uso |
|---|---|---|
| `eventos` | `eventos-service` | Eventos a la venta: nombre, fecha, lugar, precio y capacidad |
| `compras` | `eventos-service` | Compras con cantidad, precio unitario y total |
| `tickets` | `eventos-service` | Tickets PDF: ubicación en EFS y S3, SHA-256, versión y estado |
| `tickets_cola` | `eventos-service` | Mensajes ya consumidos de la cola `tickets.cola1` |
| `solicitudes_compra` | `bff-service` | Estado de cada solicitud de la cola `compras.solicitudes`; evita comprar dos veces |

`tickets_cola` y `solicitudes_compra` no tienen llaves foráneas: guardan los datos del mensaje tal como llegó. Una compra puede tener más de un ticket en el historial, pero solo uno vigente.

## Ejecución

RDS no tiene acceso público, así que los scripts se ejecutan desde la EC2 o desde otra máquina de la misma red:

```bash
psql "host=<endpoint de RDS> dbname=eventos user=<usuario> sslmode=require" -f 01_esquema.sql
psql "host=<endpoint de RDS> dbname=eventos user=<usuario> sslmode=require" -f 02_datos_iniciales.sql
```

Si la base está vacía, los microservicios también crean sus tablas al arrancar: `eventos-service` con Hibernate (`DDL_AUTO=update`) y `bff-service` con su `schema.sql`. Con `DDL_AUTO=validate`, Hibernate solo comprueba que el esquema coincida con el código.
