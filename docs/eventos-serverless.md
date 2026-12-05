# Cola SQS, Lambda y API Gateway

## Qué problema resuelve

Cuando un vecino crea una solicitud, el **coordinador de operaciones** tiene que enterarse para asignarla a una ruta, y cuando un retiro **falla** hay que contactar al vecino para reprogramarlo. Avisar dentro del mismo `POST` haría que el vecino espere al servicio de correo, y si ese servicio se cae, la solicitud fallaría.

Por eso el aviso es **asíncrono**:

```
vecino ──HTTPS──▶ API Gateway ──▶ solicitudes-service (Swarm) ──▶ MySQL
                                        │  responde 201 al instante
                                        ▼
                              cola SQS rl-solicitudes-eventos ──(3 fallos)──▶ DLQ
                                        │
                                        ▼
                              Lambda "avisos" (Java 25, sin Spring)
                                        │
                                        ▼
                              SNS ──▶ correo del coordinador
```

- **Productor:** `solicitudes-service` (`evento/SqsPublicadorEventos`).
- **Consumidor:** la Lambda `lambda-avisos` (`AvisosHandler`).

## Eventos

| Evento | Cuándo | Qué hace la Lambda |
|---|---|---|
| `SOLICITUD_CREADA` | El vecino crea una solicitud | Correo "nueva solicitud RL-… por asignar" con comuna, residuo, fecha y bloque |
| `ESTADO_ACTUALIZADO` → `FALLIDA` | Rutas marca el retiro como fallido | Correo "retiro fallido RL-…" con el motivo |
| `ESTADO_ACTUALIZADO` (otros) | `ASIGNADA`, `RETIRADA`, `CANCELADA` (el vecino la cancela) | Solo queda en el log (CloudWatch) |

El mensaje es JSON (`EventoSolicitud`) y **no lleva la dirección ni datos personales del vecino**.

## Decisiones

| Decisión | Para qué |
|---|---|
| El evento sale con `@TransactionalEventListener` | Solo se avisa cuando la solicitud quedó guardada; si la transacción se deshace, no sale nada |
| Se envía en un hilo virtual | El `POST` no espera la respuesta de AWS |
| Si SQS no responde, se registra en el log y la solicitud se crea igual | El vecino no depende de la cola |
| Sin `EVENTOS_COLA_URL` (local, tests, Compose) se usa `PublicadorEventosNulo` | Se puede desarrollar sin AWS |
| Credenciales del rol de la EC2 (`LabInstanceProfile`) | No hay llaves de AWS en el código ni en la imagen |
| `ReportBatchItemFailures` | Si falla un mensaje del lote, solo ese vuelve a la cola |
| DLQ con `maxReceiveCount: 3` | Un mensaje que falla 3 veces queda guardado 14 días para revisarlo, sin bloquear la cola |
| `VisibilityTimeout: 180` (6 veces el timeout de la Lambda) | Recomendación de AWS: un mensaje en proceso no lo toma otra invocación |
| Un mensaje que no es JSON se descarta | Reintentarlo no lo arregla |
| Lambda en Java puro, sin Spring | Arranca más rápido (menos *cold start*) |

## API Gateway (HTTP API)

Es la **única entrada pública** del servicio, con HTTPS.

| Ruta publicada | Para qué |
|---|---|
| `POST /api/v1/solicitudes` | Crear solicitud |
| `GET /api/v1/solicitudes/{proxy+}` | Mis solicitudes, por id, por folio e historial |
| `PUT /api/v1/solicitudes/{id}` | Editar (solo `PENDIENTE`) |
| `DELETE /api/v1/solicitudes/{id}` | Cancelar (eliminación lógica) |
| `GET /actuator/health` | Salud |

- **`/api/v1/internal/**` no se publica**: el cambio de estado solo lo hacen rutas y flota por la red interna, con `X-Internal-Key`. Desde el API Gateway responde 404.
- **Límite de peticiones:** 20 por segundo, con ráfagas de hasta 50. Protege al backend de abusos.
- **CORS** solo para los métodos que usa el vecino (GET, POST, PUT, DELETE).
- **Logs de acceso** en CloudWatch: IP, ruta, estado y latencia de cada petición.
- El JWT lo sigue validando `solicitudes-service`: el gateway reenvía el header `Authorization`.

## Archivos

| Archivo | Qué es |
|---|---|
| `lambda-avisos/serverless.yml` | Infraestructura como código: cola, DLQ, Lambda, tema SNS, suscripción por correo y API Gateway |
| `lambda-avisos/src/main/java/.../AvisosHandler.java` | Código de la Lambda |
| `lambda-avisos/src/test/java/.../AvisosHandlerTest.java` | Pruebas de la Lambda (sin AWS) |
| `src/main/java/.../evento/` | Productor en solicitudes-service |
| `pruebas/e2e.sh` | Prueba de punta a punta |
| `pruebas/token.sh` | Genera un JWT igual al de auth-service para las pruebas |

## Desplegar

Lo hace el pipeline en `main` (job "Cola SQS, Lambda y API Gateway"). A mano, con las credenciales del Learner Lab:

```bash
./mvnw -B -f lambda-avisos/pom.xml package
```
```bash
cd lambda-avisos
```
```bash
npx serverless@3.38.0 deploy --stage prod --param="backendUrl=http://<ip-del-swarm>:8082" --param="avisoEmail=<correo>"
```

AWS manda un correo para **confirmar la suscripción** a SNS: hay que aceptarlo una vez.

Variable en GitHub (pestaña **Variables**): `ALERTA_EMAIL` = correo que recibe los avisos.

## Probar

Prueba completa (la corre el pipeline en el job "Prueba e2e"):

```bash
JWT_SECRET=<el del grupo> INTERNAL_API_KEY=<la del grupo> bash pruebas/e2e.sh <url-del-api-gateway> http://<ip-del-swarm>:8082
```

Ver los mensajes de la Lambda:

```bash
aws logs tail /aws/lambda/rl-solicitudes-eventos-prod-avisos --since 10m
```

Ver la cola y la DLQ:

```bash
aws sqs get-queue-attributes --queue-url <url-de-la-cola> --attribute-names ApproximateNumberOfMessages
```
