# Plataforma de venta de entradas para eventos

Sistema de venta de entradas con un frontend web y dos microservicios Spring Boot. El cliente inicia sesión con **Azure**, elige un evento y una cantidad, recibe el resumen de su compra y descarga su ticket en PDF. El administrador agrega eventos y procesa las solicitudes de compra.

- **`eventos-frontend`** (React): pantallas para el cliente y el administrador, con inicio de sesión de Microsoft.
- **`bff-service`** (Backend for Frontend): atiende al frontend y orquesta las colas de compras en **RabbitMQ**.
- **`eventos-service`**: eventos, compras y tickets. Guarda los datos en **Amazon RDS for PostgreSQL** y los PDF en **Amazon EFS** y **Amazon S3**.

Todas las llamadas pasan por **API Gateway**, que valida el token JWT de Azure antes de llegar a la EC2; **Spring Security** lo vuelve a validar en cada microservicio y aplica los roles. Cada push a `main` ejecuta un pipeline de **GitHub Actions** que prueba las tres piezas, publica sus imágenes en **Docker Hub** y las despliega en una instancia **EC2**.

El paso a paso de la configuración y las evidencias de funcionamiento están en el [informe del proyecto](docs/Informe_EFT_S9_CDY2204.pdf).

## Índice

- [Arquitectura](#arquitectura)
- [Stack](#stack)
- [Compra de entradas](#compra-de-entradas)
- [Seguridad](#seguridad)
- [Mensajería con RabbitMQ](#mensajería-con-rabbitmq)
- [Endpoints](#endpoints)
- [Ciclo de vida de un ticket](#ciclo-de-vida-de-un-ticket)
- [Base de datos](#base-de-datos)
- [Configuración](#configuración)
- [Ejecución local y pruebas](#ejecución-local-y-pruebas)
- [Despliegue continuo](#despliegue-continuo)
- [Estructura del proyecto](#estructura-del-proyecto)
- [Autora](#autora)

## Arquitectura

```mermaid
flowchart LR
    nav[Navegador] -- inicio de sesión --> azure[(Azure<br/>Entra External ID)]
    azure -. JWT con el rol .-> nav
    nav -- /app y /bff --> apigw[API Gateway<br/>autorizador JWT]
    postman[Postman] -- /api, /s3 y /bff --> apigw
    subgraph ec2[EC2 · Amazon Linux 2023 · red Docker eventos-net]
        web[eventos-frontend<br/>nginx :8082]
        bff[bff-service<br/>Spring Boot :8081]
        app[eventos-service<br/>Spring Boot :8080]
        mq[rabbitmq<br/>compras.* y tickets.*]
        bff -- mismo token --> app
        bff <--> mq
        app <--> mq
    end
    apigw --> web
    apigw --> bff
    apigw --> app
    app -- NFS 2049 --> efs[(Amazon EFS)]
    app -- rol de la instancia --> s3[(Amazon S3<br/>evento/usuario/ticket.pdf)]
    app -- TLS 5432 --> rds[(Amazon RDS<br/>PostgreSQL)]
    bff -- TLS 5432 --> rds
    dev[Push a main] --> gha[GitHub Actions] --> hub[(Docker Hub)]
    gha -- SSH --> ec2
```

- **El frontend y la API comparten origen** (`/prod/app` y `/prod/bff` en el API Gateway), por lo que el navegador no necesita CORS.
- **EFS** guarda la copia de trabajo de cada ticket. El sistema de archivos se monta en `/mnt/efs` de la EC2 y el contenedor lo ve en `/app/efs`.
- **S3** guarda el ticket definitivo en `evento{idEvento}/{usuario}/ticket{nnn}.pdf`, por ejemplo `evento1/usuariox/ticket001.pdf`, con metadatos (evento, usuario, código, versión y fecha de emisión).
- **RDS** guarda eventos, compras, tickets, solicitudes y los mensajes ya procesados. No tiene acceso público: solo acepta conexiones desde el security group de la EC2.
- **Credenciales:** el código no contiene ninguna. En la EC2, el SDK de AWS usa el rol de la instancia (LabInstanceProfile), que AWS renueva solo. En local se leen de variables de entorno.
- **Integridad:** cada PDF tiene un SHA-256 que se guarda en la base de datos y se envía a S3 (`x-amz-checksum-sha256`, que S3 verifica al recibirlo). Se vuelve a comprobar en cada descarga.

## Stack

| Componente | Versión |
|---|---|
| Java | 21 |
| Spring Boot | 4.1.2 (Spring MVC, Data JPA, Validation, Actuator) |
| Spring Security | 7.1.2 (OAuth2 Resource Server con JWT) |
| AWS SDK for Java v2 (S3) | 2.57.11 |
| Apache PDFBox | 3.0.8 |
| Spring AMQP | 4.1.2 |
| RabbitMQ | 4.4.1 (imagen oficial `rabbitmq:4.4.1-management`) |
| Base de datos | PostgreSQL 18 (Amazon RDS) |
| Contenedores Java | Eclipse Temurin 21 JRE, usuario sin privilegios |
| Frontend | React 19, TypeScript, Vite 8 y MSAL Browser 5, servido por nginx |
| CI/CD | GitHub Actions, Docker Hub, EC2 |

## Compra de entradas

```mermaid
sequenceDiagram
    actor C as Cliente
    participant B as bff-service
    participant Q as compras.solicitudes
    participant E as eventos-service
    actor A as Administrador
    C->>B: POST /bff/compras (evento, cantidad, asistente)
    B->>E: GET /api/eventos/{id}
    B->>Q: publica la solicitud
    B-->>C: 202 con el resumen (evento, entradas, precio unitario y total)
    A->>B: POST /bff/compras/procesar
    Q->>B: entrega la solicitud
    B->>E: POST /api/compras
    B->>E: POST /api/tickets (PDF en EFS y S3)
    B-->>A: compra y ticket de cada solicitud
    C->>B: GET /bff/tickets/{id}/descargar
```

- **El usuario sale del token**, nunca del cuerpo de la solicitud.
- **Capacidad:** se revisa al solicitar y otra vez al comprar. Si dos solicitudes caben por separado pero no juntas, la segunda termina en `compras.errores` con el motivo, y el cliente lo ve en «Mis tickets».
- **Sin compras repetidas:** el id de cada solicitud se guarda en la tabla `solicitudes_compra`. Solo una solicitud `PENDIENTE` se puede comprar, así que un mensaje reentregado no compra de nuevo. Si no se sabe si una compra alcanzó a registrarse, va a errores en lugar de repetirse.
- **Reintentos seguros:** si `eventos-service` no está disponible o venció el token de quien procesa, el mensaje vuelve a la cola. Si la compra quedó registrada y solo faltó el ticket, el reintento genera únicamente el ticket.

## Seguridad

Cada llamada debe traer la cabecera `Authorization: Bearer <token>`, con un JWT emitido por Azure.

- **API Gateway** valida la firma, el emisor (`iss`), la audiencia (`aud`) y la vigencia. Si el token falta o no es válido, responde **401** y la petición no llega a la EC2.
- **Spring Security** repite esas validaciones con las llaves públicas de Azure (JWKS). Así el backend sigue protegido aunque alguien lo llame directo en el puerto 8080. Además aplica los roles y la propiedad de los datos: responde **401** sin token o con un token inválido, y **403** si el rol no alcanza o el recurso es de otro usuario.
- Los errores 401 y 403 usan el mismo formato JSON que el resto de las respuestas de error.
- `GET /actuator/health` es la única ruta pública de los microservicios. La usa el pipeline y no se publica en el API Gateway. Los archivos del frontend (`/app`) también son públicos: no contienen datos ni secretos.

**Roles** (valor del claim configurado en `JWT_ROL_CLAIM`, sin distinguir mayúsculas):

| Operación | `admin` | `cliente` |
|---|---|---|
| Ver los eventos | ✅ | ✅ |
| Agregar eventos y ver estadísticas | ✅ | ❌ 403 |
| Solicitar una compra y recibir su resumen (`POST /bff/compras`) | ✅ | ✅ a su nombre |
| Procesar la cola de compras y ver sus errores | ✅ | ❌ 403 |
| Ver y descargar compras y tickets | ✅ todos | ✅ solo los propios |
| Registrar compras directamente; generar, subir, modificar y eliminar tickets; colas de tickets y `/s3/{bucket}` | ✅ | ❌ 403 |

El dueño de una compra o de un ticket es su `usuario`, tomado del claim configurado en `JWT_USUARIO_CLAIM`; si ese claim es un correo, se usa la parte anterior a `@`. Las compras del cliente entran siempre por la cola del BFF. Los endpoints `/s3/{bucket}` solo operan sobre el bucket configurado.

**Inicio de sesión del frontend:** MSAL usa el flujo *Authorization Code* con PKCE sobre la plataforma *Aplicación de página única* del registro en Azure. El token queda en `sessionStorage` y se envía solo al BFF, que lo reenvía a `eventos-service`: el BFF no tiene credenciales propias.

**Cómo obtener un token en Postman:** en *Authorization*, elija el tipo **OAuth 2.0** y use *Get New Access Token* con el flujo *Authorization Code (With PKCE)* de la aplicación registrada en Azure. La URL de callback es `https://oauth.pstmn.io/v1/callback`. Los datos de la aplicación no se guardan en este repositorio.

## Mensajería con RabbitMQ

RabbitMQ corre en un contenedor Docker y tiene dos flujos, cada uno con su cola de errores:

| Flujo | Produce | Cola | Consume | Cola de errores |
|---|---|---|---|---|
| Compras (`bff-service`) | `POST /bff/compras` | `compras.solicitudes` | `POST /bff/compras/procesar` | `compras.errores`, por el exchange `compras.dlx` |
| Tickets (`eventos-service`) | Cada operación que cambia un ticket | `tickets.cola1` | `POST /api/cola/procesar` | `tickets.cola2.errores`, por el exchange `tickets.dlx` |

El flujo de compras se describe en [Compra de entradas](#compra-de-entradas). El de tickets funciona así:

```mermaid
flowchart LR
    op[Generar, subir, modificar<br/>o eliminar un ticket] --> ex{{exchange<br/>tickets}}
    ex --> c1[[Cola 1<br/>tickets.cola1]]
    c1 --> proc[POST /api/cola/procesar]
    proc --> bd[(RDS<br/>tabla tickets_cola)]
    op -. falla la operación o la publicación .-> dlx{{Dead Letter Exchange<br/>tickets.dlx}}
    proc -. no se puede guardar .-> dlx
    c1 -. mensaje rechazado .-> dlx
    dlx --> c2[[Cola 2<br/>tickets.cola2.errores]]
```

- **Productor:** cada operación que cambia un ticket publica un mensaje JSON con sus datos en la **cola 1**, una vez confirmada la transacción en la base. El broker confirma cada mensaje (*publisher confirms*) y devuelve los que no puede enrutar (*returns*). La respuesta de la operación incluye `mensaje`, con el id y la cola que lo recibió.
- **Consumidor:** `POST /api/cola/procesar` lee los mensajes pendientes de la cola 1 y guarda cada uno en la tabla `tickets_cola`. Un mensaje sale de la cola solo cuando quedó guardado o cuando pasó a la cola 2. El id del mensaje es único en la tabla, así que una reentrega no se guarda dos veces.
- **Errores:** la **cola 2** recibe todos los mensajes que fallan, con el origen y el motivo en las cabeceras `x-origen` y `x-motivo`:
  - `OPERACION`: falló la operación del ticket (por ejemplo, S3 no respondió);
  - `PUBLICACION`: la cola 1 no recibió el mensaje;
  - `CONSUMO`: el mensaje no se pudo guardar (ticket eliminado mientras esperaba, datos incompletos o error de la base de datos).
- Si RabbitMQ no está disponible, la operación del ticket termina igual; la respuesta y el log informan que el mensaje no se envió.

En ambos flujos, las colas, los exchanges y los mensajes son durables: sobreviven a un reinicio del contenedor.

## Endpoints

Base: la URL de invocación del API Gateway (o `http://<host>:8080` directo a la EC2, también con token). Todas las respuestas de error son JSON con `status`, `mensaje`, `ruta` y, cuando corresponde, `detalles`.

### Frontend y compras (`bff-service`, `/bff`)

| Método | Ruta | Rol | Descripción |
|---|---|---|---|
| `GET` | `/bff/perfil` | admin, cliente | Usuario y rol del token |
| `GET` | `/bff/eventos` | admin, cliente | Lista de eventos |
| `POST` | `/bff/eventos` | admin | Agrega un evento |
| `POST` | `/bff/compras` | admin, cliente | **Produce** un mensaje en `compras.solicitudes` y responde 202 con el resumen. Body: `eventoId`, `cantidad`, `nombreAsistente`, `correoAsistente` |
| `GET` | `/bff/compras` | admin, cliente | Estado de las solicitudes (el cliente ve solo las suyas) |
| `POST` | `/bff/compras/procesar?maximo=` | admin | **Consume** la cola: registra cada compra y genera su ticket. `maximo`: 1 a 100 (20 por defecto) |
| `GET` | `/bff/compras/errores?maximo=` | admin | Muestra la cola `compras.errores` con el motivo de cada mensaje, sin sacarlos |
| `GET` | `/bff/tickets` | admin, cliente | Tickets (el cliente ve solo los suyos) |
| `GET` | `/bff/tickets/{id}/descargar` | admin, cliente | PDF del ticket |

### Tickets (`eventos-service`, `/api/tickets`)

| Método | Ruta | Descripción |
|---|---|---|
| `POST` | `/api/tickets` | **Genera** el ticket PDF en EFS y lo **sube automáticamente** a S3. Body: `compraId`, `nombreAsistente`, `correoAsistente` |
| `POST` | `/api/tickets/{id}/subir` | **Sube** (o vuelve a subir) a S3 el ticket que está en EFS |
| `GET` | `/api/tickets/{id}` | Detalle del ticket (estado, clave S3, ruta EFS, SHA-256, versión) |
| `GET` | `/api/tickets/{id}/descargar` | **Descarga** el PDF desde S3. Cabecera `X-Checksum-SHA256` |
| `GET` | `/api/tickets/descargar?usuario=&eventoId=` | **Descarga por usuario o por evento** (o ambos): ZIP con la estructura de carpetas de S3 y `SHA256SUMS.txt` |
| `PUT` | `/api/tickets/{id}` | **Modifica** `cantidad`, `nombreAsistente` o `correoAsistente`. Regenera el PDF y lo reemplaza en la **misma** clave de S3 y la **misma** ruta de EFS. Cambiar `eventoId` o `usuario` responde 400 |
| `DELETE` | `/api/tickets/{id}` | **Elimina** un ticket: valida que exista (404 si no), lo borra de S3 y de EFS y lo deja como `ELIMINADO` en el historial |
| `GET` | `/api/tickets/historial` | **Historial** de tickets generados. Filtros combinables: `usuario`, `eventoId`, `estado` (`GENERADO`, `SUBIDO`, `ELIMINADO`), `desde` y `hasta` (`yyyy-MM-dd`). Orden: más reciente primero |

### Eventos, compras y estadísticas

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/api/eventos` | Lista de eventos con nombre, fecha, precio y entradas disponibles |
| `GET` | `/api/eventos/{id}` | Detalle de un evento |
| `POST` | `/api/eventos` | Crea un evento: `nombre`, `fecha` (`2027-03-20T14:00:00`), `lugar`, `precio`, `capacidad` |
| `POST` | `/api/compras` | Registra una compra (reserva): `eventoId`, `usuario`, `cantidad`. Valida la capacidad (409 si no hay cupo) |
| `GET` | `/api/compras/{id}` | Resumen de la compra: evento, entradas, precio unitario y total |
| `GET` | `/api/compras/{id}/resumen` | Resumen de compra en PDF con los datos reales (alias: `/api/resumen/descargar/{id}`) |
| `GET` | `/api/eventos/{id}/estadisticas` | **Estadísticas de ventas y reservas** del evento |
| `GET` | `/api/eventos/estadisticas` | Estadísticas de todos los eventos |

**Definiciones usadas en las estadísticas:**
- **Reserva:** compra registrada; las entradas quedan apartadas.
- **Venta:** compra con ticket emitido y vigente.

Por eso la respuesta distingue `reservas`, `entradasReservadas`, `ventas`, `entradasVendidas`, `entradasSinTicket`, `entradasDisponibles`, `ocupacionPorcentaje`, `recaudacion` (suma de las ventas), `usuariosDistintos` y `ticketsEliminados`.

### Colas (`/api/cola`)

| Método | Ruta | Descripción |
|---|---|---|
| `POST` | `/api/cola/procesar?maximo=` | **Consume** los mensajes pendientes de la cola 1 y los guarda en la tabla `tickets_cola`. Responde cuántos leyó, guardó y envió a la cola 2. `maximo`: 1 a 500 (100 por defecto) |
| `GET` | `/api/cola/errores?maximo=` | Muestra los mensajes de la cola 2 con su origen y motivo, sin sacarlos de la cola |

### Archivos en un bucket (`/s3/{bucket}`)

| Método | Ruta | Descripción |
|---|---|---|
| `GET` | `/s3/{bucket}/objects?prefijo=` | Lista objetos; con `prefijo` muestra una carpeta (por ejemplo `evento1/`) |
| `GET` | `/s3/{bucket}/object?key=` | Descarga un objeto |
| `POST` | `/s3/{bucket}/object?key=` | Sube un archivo nuevo (multipart `file`); 409 si la clave ya existe |
| `PUT` | `/s3/{bucket}/object?key=` | Reemplaza el archivo en la misma carpeta y con el mismo nombre; 404 si no existe |
| `DELETE` | `/s3/{bucket}/object?key=` | Elimina validando antes que exista; 404 si no existe |

`GET /actuator/health` informa el estado de la aplicación; el pipeline lo usa para confirmar el despliegue.

## Ciclo de vida de un ticket

1. `POST /api/eventos` crea el evento y `POST /api/compras` registra la reserva del usuario.
2. `POST /api/tickets` genera el PDF con los datos reales (evento, fecha, asistente, entradas, precio unitario, total, código único) en `/app/efs/tickets/evento{id}/{usuario}/ticket{nnn}.pdf`.
3. El mismo PDF se sube a S3 con la clave `evento{id}/{usuario}/ticket{nnn}.pdf` y el estado pasa a `SUBIDO`. Si S3 no responde, el ticket queda en EFS como `GENERADO` y la respuesta indica cómo reintentar con `POST /api/tickets/{id}/subir`.
4. `PUT /api/tickets/{id}` aumenta la versión, recalcula el total si cambia la cantidad y reemplaza el archivo en la misma ruta.
5. `DELETE /api/tickets/{id}` borra los archivos y conserva el registro para el historial y las estadísticas.

El nombre de usuario forma parte de la ruta: se guarda en minúsculas y solo admite letras, números, punto, guion y guion bajo (3 a 40 caracteres).

## Base de datos

Los scripts de PostgreSQL están en [`db/`](db/README.md): `01_esquema.sql` crea las tablas, restricciones e índices, y `02_datos_iniciales.sql` agrega eventos de ejemplo.

## Configuración

No hay secretos en el repositorio. Todo lo variable se toma de variables de entorno; para ejecutar en local, copie el `.env.example` de cada pieza como `.env` (en el frontend, `.env.local`); esos archivos están excluidos de git.

**Microservicios** (`bff-service` usa las mismas variables de base de datos, RabbitMQ y `JWT_*`):

| Variable | Descripción | Valor por defecto |
|---|---|---|
| `S3_BUCKET` | Bucket donde se guardan los tickets | (obligatoria para subir a S3) |
| `AWS_REGION` | Región de AWS | `us-east-1` |
| `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN` | Credenciales de AWS Academy, solo para ejecución local | (en la EC2 se usa el rol de la instancia) |
| `EFS_BASE_PATH` | Carpeta de trabajo de los tickets | `./efs-local` (en el contenedor: `/app/efs`) |
| `DB_URL` | URL JDBC de PostgreSQL, por ejemplo `jdbc:postgresql://<endpoint>:5432/eventos?sslmode=require` | (obligatoria) |
| `DB_USERNAME`, `DB_PASSWORD` | Usuario y contraseña de la base de datos | (obligatorias) |
| `RABBITMQ_HOST`, `RABBITMQ_PORT` | Dirección de RabbitMQ | `localhost`, `5672` |
| `RABBITMQ_USER`, `RABBITMQ_PASSWORD` | Usuario y contraseña de RabbitMQ | (obligatorias) |
| `JWT_ISSUER_URI` | Emisor exacto de los tokens (`issuer` del documento `.well-known/openid-configuration`) | (obligatoria) |
| `JWT_JWK_SET_URI` | URL de las llaves públicas (`jwks_uri` del mismo documento) | (obligatoria) |
| `JWT_AUDIENCE` | Audiencias aceptadas en `aud`, separadas por coma | (obligatoria) |
| `JWT_ROL_CLAIM` | Claim que trae el rol (`admin` o `cliente`) | (obligatoria) |
| `JWT_USUARIO_CLAIM` | Claim que identifica al usuario dueño de los tickets | (obligatoria) |
| `EVENTOS_URL` | Solo `bff-service`: dirección de `eventos-service` | `http://localhost:8080` |

**Frontend** (datos públicos de Azure, se incluyen al compilar): `VITE_AZURE_AUTHORITY` (`https://login.microsoftonline.com/<id del inquilino>`) y `VITE_AZURE_CLIENT_ID`.

Si falta alguna variable `JWT_*`, la aplicación no arranca e indica cuáles faltan. Así nunca queda en ejecución sin validar los tokens.

## Ejecución local y pruebas

```bash
./mvnw spring-boot:run                        # eventos-service en http://localhost:8080
cd bff-service && ./mvnw spring-boot:run      # bff-service en http://localhost:8081
cd frontend && npm install && npm run dev     # frontend en http://localhost:5173

./mvnw test                                   # 37 pruebas de eventos-service
cd bff-service && ./mvnw test                 # 17 pruebas de bff-service
cd frontend && npm test                       # 5 pruebas del frontend
```

Para ejecutar la aplicación en local se necesita un PostgreSQL y un RabbitMQ; basta con un contenedor de cada uno. Vite reenvía `/bff` a `bff-service`, así que tampoco hace falta CORS.

Las pruebas de los microservicios necesitan Docker, pero no AWS ni Azure:
- PostgreSQL 18 y RabbitMQ se levantan en contenedores con Testcontainers.
- S3 se simula en memoria y EFS se reemplaza por una carpeta temporal. En las del BFF, `eventos-service` es un servidor HTTP de prueba.
- Los tokens se firman con una llave RSA generada en la propia prueba y se validan con las mismas reglas de producción (emisor, audiencia y vigencia).

Las de `eventos-service` cubren:
- la ruta `evento/usuario/ticket.pdf` y el contenido real del PDF;
- la subida automática y la manual;
- la integridad SHA-256 (incluido un archivo alterado en S3, que responde 502);
- el reemplazo en la misma clave al modificar;
- el 404 al eliminar algo inexistente;
- los ZIP por usuario y por evento;
- los filtros del historial y las estadísticas;
- las colas:
  - cada operación de ticket publica en la cola 1;
  - el consumidor guarda en la tabla `tickets_cola` y no duplica reentregas;
  - las fallas de la operación, de la publicación y del consumo, y los mensajes rechazados (DLX), terminan en la cola 2;
  - RabbitMQ caído no detiene la operación del ticket;
- la seguridad:
  - 401 sin token o con un token inválido, de otra llave, vencido, de otro emisor o de otra audiencia;
  - 403 sin rol, con el rol `cliente` en los endpoints del administrador y sobre compras o tickets de otro usuario;
  - el health check público;
  - `/s3` limitado al bucket configurado.

Las de `bff-service` cubren el resumen y el mensaje publicado, la compra y el ticket al procesar, la falla por capacidad, los mensajes repetidos o inválidos, los reintentos, la falta de respuesta de `eventos-service`, RabbitMQ sin enrutar, los roles y el reenvío del token. Las del frontend cubren el inicio de sesión, lo que ve cada rol, la compra con su resumen y los errores.

## Despliegue continuo

`.github/workflows/deploy.yml` se ejecuta con cada push a `main` que no sea solo de documentación (también se puede lanzar a mano):

1. **Pruebas:** en paralelo, `./mvnw verify` de los dos microservicios (JDK 21) y las pruebas y la compilación del frontend (Node 24).
2. **Imágenes:** construye y publica `eventos-service`, `bff-service` y `eventos-frontend` en Docker Hub, con las etiquetas `latest` y el sha del commit.
3. **Despliegue:** se conecta por SSH a la EC2 y ejecuta [`.github/scripts/desplegar-ec2.sh`](.github/scripts/desplegar-ec2.sh), que:
   - monta el EFS en `/mnt/efs` si no está montado y lo deja en `/etc/fstab`, para que vuelva a montarse si se reinicia la instancia;
   - crea la red de Docker `eventos-net` y el contenedor `rabbitmq` si no existen, con un volumen para conservar las colas;
   - reemplaza los tres contenedores por la versión del commit, cada uno con su límite de memoria;
   - espera a que cada uno responda antes de seguir. Si alguno no responde, muestra sus logs y el pipeline falla.

| Contenedor | Puerto en la EC2 | Memoria |
|---|---|---|
| `rabbitmq` | 15672, solo desde la propia instancia | 400 MB |
| `eventos-service` | 8080 | 650 MB |
| `bff-service` | 8081 | 450 MB |
| `eventos-frontend` | 8082 | 64 MB |

**Secrets del repositorio:** `DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`, `EC2_HOST` (IP elástica), `EC2_SSH_KEY` (llave privada del key pair), `S3_BUCKET`, `EFS_DNS` (DNS del sistema de archivos EFS), `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `RABBITMQ_USER` y `RABBITMQ_PASSWORD`.

**Variables del repositorio** (no son secretas: son datos públicos de Azure): `JWT_ISSUER_URI`, `JWT_JWK_SET_URI`, `JWT_AUDIENCE`, `JWT_ROL_CLAIM`, `JWT_USUARIO_CLAIM`, `AZURE_AUTHORITY` y `AZURE_CLIENT_ID`. Las dos últimas las usa la compilación del frontend.

**Infraestructura en AWS** (región `us-east-1`):

| Recurso | Configuración |
|---|---|
| EC2 | Amazon Linux 2023, con perfil de instancia `LabInstanceProfile` e IP elástica |
| Security group de la EC2 | Entrada 22 (SSH), 8080 (`eventos-service`), 8081 (`bff-service`), 8082 (`eventos-frontend`) y NFS 2049 desde el mismo security group |
| RabbitMQ | Contenedor en la EC2. El puerto 5672 no se publica y la consola (15672) solo escucha en la propia instancia |
| API Gateway | HTTP API con autorizador JWT en todas las rutas `/api`, `/s3` y `/bff`; las rutas `/app` sirven el frontend |
| RDS | PostgreSQL 18, sin acceso público; entrada 5432 solo desde el security group de la EC2 |
| EFS | VPC por defecto; cada mount target usa el security group de la EC2 |
| S3 | Bucket privado, con acceso público bloqueado |

## Estructura del proyecto

```
src/, pom.xml, Dockerfile          eventos-service
├── config/        Cliente S3, reloj de Chile, colas de RabbitMQ y SecurityConfig (JWT de Azure, roles por ruta)
├── controller/    EventoController, CompraController, TicketController, ColaController, AwsS3Controller
├── dto/           Records de entrada y salida con Bean Validation
├── exception/     Excepciones de dominio y manejador global de errores (JSON)
├── mensajeria/    Productor, publicador y consumidor de las colas de tickets
├── model/         Evento, Compra, Ticket, TicketProcesado (mensajes de la cola 1) y enumeraciones
├── repository/    Repositorios JPA (historial y estadísticas resueltos en la base de datos)
├── seguridad/     Propiedad de los datos (ControlAcceso) y respuestas 401/403 en JSON
└── service/       Lógica de eventos, compras y tickets; EFS, S3, PDF y checksums
bff-service/                       Backend for Frontend
├── cliente/       Llamadas a eventos-service con el token del usuario
├── config/        Colas de compras, cliente HTTP y SecurityConfig
├── controller/    CompraController (produce y consume) y FrontendController
├── mensajeria/    Publicador y consumidor de las colas de compras
├── servicio/      Orquestación de la compra
└── solicitud/     Estado de cada solicitud en la tabla solicitudes_compra
frontend/                          React: vistas de ingreso, eventos, compra, tickets y cola
db/                                Scripts de PostgreSQL
docs/                              Informe del proyecto
.github/workflows/deploy.yml       Pipeline CI/CD
.github/scripts/desplegar-ec2.sh   Montaje de EFS, RabbitMQ y despliegue en la EC2
```

## Autora

| | |
|---|---|
| Estudiante | María Ibaceta Jofre |
| Carrera | Analista Programador |
| Asignatura | Desarrollo Cloud Native (CDY2204) |
| Docente | Alonso Esteban Castillo Pizarro |
