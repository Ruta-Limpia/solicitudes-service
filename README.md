# solicitudes-service

Microservicio de **solicitudes de retiro** de RutaLimpia. El vecino crea y consulta sus solicitudes de retiro de reciclaje; al crearla queda en estado `PENDIENTE` con un folio de recepción (`RL-yyyyMMdd-000000`). Mientras está `PENDIENTE` el vecino puede editarla o cancelarla (`CANCELADA`). Los cambios de estado (`ASIGNADA`, `RETIRADA`, `FALLIDA`) llegan por un endpoint interno desde los otros servicios, y cada cambio queda en el historial de la solicitud.

## Stack

- Java 25 · Spring Boot 4.1.1 · Maven (wrapper incluido)
- Spring Web, Spring Data JPA, Validation, Spring Security (JWT), Lombok
- MySQL 8 en Docker
- springdoc-openapi (Swagger)

## Requisitos

- JDK 25
- Docker

## Cómo ejecutarlo

**1. Clonar el repositorio**

```bash
git clone https://github.com/Ruta-Limpia/solicitudes-service.git
cd solicitudes-service
```

**2. Levantar MySQL en Docker** (puerto 3307 del equipo)

```bash
docker run -d --name mysql-rutalimpia-ms-solicitudes -p 3307:3306 -e MYSQL_ROOT_PASSWORD=root -e MYSQL_DATABASE=rl_solicitudes mysql:8
```

Si el contenedor ya existe: `docker start mysql-rutalimpia-ms-solicitudes`.

**3. Compilar, ejecutar los tests y empaquetar**

```bash
./mvnw clean package
```

Genera `target/solicitudes-service-0.0.1-SNAPSHOT.jar`. Los tests usan una base H2 en memoria, así que no necesitan MySQL.

**4. Ejecutar**

```bash
java -jar target/solicitudes-service-0.0.1-SNAPSHOT.jar
```

o, sin empaquetar: `./mvnw spring-boot:run`. El servicio queda en `http://localhost:8082` y al arrancar JPA crea la tabla `solicitudes`.

## Configuración

`src/main/resources/application.properties`. Cada valor se puede cambiar con una variable de entorno; si no viene, se usa el valor local:

| Propiedad | Variable de entorno | Valor local |
|---|---|---|
| `server.port` | | `8082` |
| `spring.datasource.url` | `DB_URL` | `jdbc:mysql://localhost:3307/rl_solicitudes` |
| `spring.datasource.username` / `password` | `DB_USER` / `DB_PASSWORD` | `root` / `root` |
| `spring.jpa.hibernate.ddl-auto` | | `update` (JPA crea y actualiza las tablas desde las entidades) |
| `app.jwt.secret` | `JWT_SECRET` | secreto HS256 compartido con auth-service |
| `app.internal.key` | `INTERNAL_API_KEY` | clave del header `X-Internal-Key` para `/api/v1/internal/**` |

`GET /actuator/health` es público: lo usan el healthcheck de Docker, Swarm y el pipeline.

## Docker, Docker Swarm y CI/CD

- Docker, Swarm y pipeline (decisiones, scripts, cómo agregar nodos y configurar GitHub): [`docs/swarm.md`](docs/swarm.md)
- Cola SQS, Lambda y API Gateway: [`docs/eventos-serverless.md`](docs/eventos-serverless.md)

| Archivo | Para qué |
|---|---|
| `Dockerfile`, `.dockerignore` | Imagen en dos etapas, sin root, con healthcheck |
| `docker-compose.yml` | El servicio + MySQL en local |
| `docker-stack.yml` | Stack de Swarm: 2 réplicas, actualización sin caída, rollback y secretos |
| `swarm/*.sh` | Iniciar manager, unir worker, crear secretos, desplegar, escalar y ver estado |
| `deploy/*.sh` | Preparar la EC2, crear los recursos de AWS y probar con Compose |
| `.github/workflows/ci-cd.yml` | Build y tests → imagen → Amazon ECR → Serverless → deploy en Swarm (EC2) → prueba e2e |
| `lambda-avisos/` | Lambda que lee la cola SQS y avisa por correo (SNS); su `serverless.yml` crea la cola, la DLQ y el API Gateway |
| `pruebas/e2e.sh` | Prueba de punta a punta contra el API Gateway |
| `pruebas/carga.sh`, `swarm/monitorear.sh` | Prueba de carga y monitoreo de las réplicas (ver `docs/swarm.md`) |
| `pruebas/postman/` | Colección de Postman con el CRUD y los casos de error |

Levantarlo con Docker en local:

```bash
docker compose up -d --build
```
```bash
curl http://localhost:8082/actuator/health
```

## Endpoints

Documentación interactiva: **http://localhost:8082/swagger-ui.html**

| Método | Ruta | Acceso | Descripción |
|---|---|---|---|
| POST | `/api/v1/solicitudes` | VECINO | Crea una solicitud (201, estado `PENDIENTE`, con folio) |
| GET | `/api/v1/solicitudes/mis-solicitudes` | VECINO | Lista las solicitudes del vecino del token |
| GET | `/api/v1/solicitudes/{id}` | VECINO | Obtiene una solicitud propia |
| GET | `/api/v1/solicitudes/folio/{folio}` | VECINO | Obtiene una solicitud propia por folio |
| GET | `/api/v1/solicitudes/{id}/historial` | VECINO | Historial de estados de una solicitud propia |
| PUT | `/api/v1/solicitudes/{id}` | VECINO | Edita una solicitud propia mientras está `PENDIENTE` (si no, 409) |
| DELETE | `/api/v1/solicitudes/{id}` | VECINO | Cancela una solicitud propia `PENDIENTE` (eliminación lógica → `CANCELADA`, 204) |
| PATCH | `/api/v1/internal/solicitudes/{id}/estado` | `X-Internal-Key` | Cambia el estado (`PENDIENTE→ASIGNADA`, `ASIGNADA→RETIRADA`, `ASIGNADA→FALLIDA`) |

El token se obtiene con `POST http://localhost:8081/api/v1/auth/login` en **auth-service** (usuario semilla `vecino@rutalimpia.cl`). Se envía como `Authorization: Bearer <token>`.

### Errores

Todas las respuestas de error usan el mismo formato:

```json
{ "timestamp": "2026-10-09T10:30:00", "status": 404, "error": "NOT_FOUND", "mensaje": "Solicitud 9999 no encontrada", "path": "/api/v1/solicitudes/9999" }
```

`400` validación · `401` token ausente o inválido · `403` rol o clave interna incorrectos · `404` no existe · `409` cambio de estado no permitido.

## Estructura

```
src/main/java/com/duoc/rutalimpia/solicitudes
├── controller/   SolicitudController (endpoints REST)
├── service/      SolicitudService, FolioGenerator
│   └── impl/     SolicitudServiceImpl (reglas de negocio)
├── repository/   SolicitudRepository (Spring Data JPA)
├── model/        Solicitud (tabla solicitudes) 1 ──< N HistorialEstado (tabla historial_estados)
│   └── enums/    TipoResiduo, BloqueHorario, EstadoSolicitud
├── dto/          requests y responses (records con validaciones)
├── mapper/       SolicitudMapper (entidad ↔ DTO)
├── security/     JwtUtil, JwtAuthFilter, InternalKeyFilter
├── config/       SecurityConfig, OpenApiConfig
└── exception/    ErrorResponse, GlobalExceptionHandler
```

## Pruebas con Postman

La colección `pruebas/postman/RutaLimpia_solicitudes_EFT.postman_collection.json` tiene 24 peticiones, cada una con tests que revisan el código HTTP y el cuerpo de la respuesta. Se ejecutan en orden (Runner de Postman):

| Carpeta | Qué prueba |
|---|---|
| 1. CRUD del vecino | Crear (201), listar, buscar por id y por folio, editar (PUT 200) e historial |
| 2. Manejo de errores | 401 sin token o con token alterado, 400 por datos inválidos, 404 por solicitud ajena o inexistente, ruta interna bloqueada en el gateway y 403 con clave interna incorrecta |
| 3. Rutas cambia el estado | ASIGNADA y FALLIDA por la API interna, 409 al editar una asignada o al hacer un cambio no permitido, e historial completo |
| 4. Cancelar | DELETE lógico (204), la solicitud queda CANCELADA y cancelarla de nuevo da 409 |

Antes de ejecutarla hay que llenar las variables de la colección:

| Variable | Valor |
|---|---|
| `apiUrl` | URL del API Gateway (salida de `serverless deploy`) |
| `internoUrl` | `http://<ip-del-manager>:8082` |
| `jwtSecret` | El mismo `JWT_SECRET` del servicio |
| `internalKey` | El mismo `INTERNAL_API_KEY` del servicio |

Los tokens no se piden al auth-service: el script previo de la colección los firma con `jwtSecret` (vecino 7 y vecino 8), igual que `pruebas/token.sh`. Los secretos no se guardan en el repositorio.
