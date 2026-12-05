# solicitudes-service en Docker y Docker Swarm

## 1. Imagen Docker (`Dockerfile`)

La imagen se construye en **dos etapas**:

| Etapa | Base | Qué hace |
|---|---|---|
| `build` | `eclipse-temurin:25-jdk-alpine` | Descarga las dependencias (capa en caché mientras no cambie el `pom.xml`), compila y separa el jar en capas |
| final | `eclipse-temurin:25-jre-alpine` | Solo el JRE y las capas del jar: sin código fuente, sin Maven, sin JDK |

Decisiones:
- **Usuario sin privilegios** (`spring`): si alguien vulnera la aplicación, no es root dentro del contenedor.
- **Capas del jar** ordenadas de la que menos cambia (dependencias) a la que más cambia (nuestro código): al cambiar una clase, solo se vuelve a subir la última capa.
- **`HEALTHCHECK`** contra `/actuator/health`: Docker y Swarm saben si el servicio está sano y reemplazan las réplicas que no responden.
- **`-XX:MaxRAMPercentage=60`**: la JVM respeta el límite de memoria del contenedor.
- **`-Duser.timezone=America/Santiago`**: el folio (`RL-yyyyMMdd-…`) y `fechaCreacion` usan la fecha de Chile.
- **`.dockerignore`**: solo entran `mvnw`, `.mvn`, `pom.xml` y `src/main`.

## 2. Local con Docker Compose (`docker-compose.yml`)

Levanta el servicio y su MySQL en una red propia. El servicio espera a que MySQL esté `healthy`.

```bash
docker compose up -d --build
```
```bash
docker compose ps
```
```bash
curl http://localhost:8082/actuator/health
```
```bash
docker compose down
```

`deploy/desplegar.sh` hace lo mismo y espera a que el servicio responda; lo usa el pipeline.

## 3. Docker Swarm (`docker-stack.yml`)

### Arquitectura

```
                 internet :8082
                       │
        ┌──────────────┴──────────────┐   routing mesh: cualquier nodo
        ▼                             ▼   recibe y reparte entre réplicas
┌──────────────────┐         ┌──────────────────┐
│ EC2 manager      │         │ EC2 worker       │
│ solicitudes x N  │◀──────▶│ solicitudes x N  │   red overlay "backend"
│ mysql (rl.db)    │         │                  │
└──────────────────┘         └──────────────────┘
```

### Por qué se configuró así (escalabilidad, disponibilidad y mantenibilidad)

| Decisión | Para qué |
|---|---|
| `replicas: 2` del servicio | Si una réplica o un nodo cae, la otra sigue atendiendo. Se escala con un comando |
| `update_config` con `order: start-first` | Actualización **sin caída**: levanta la réplica nueva, espera que esté sana y recién baja la antigua |
| `failure_action: rollback` + `monitor: 60s` | Si la versión nueva falla durante el primer minuto, Swarm vuelve sola a la anterior |
| `restart_policy: any` | Una réplica caída se reinicia automáticamente |
| `resources` (límite 768M, reserva 384M) | Una réplica no puede consumir toda la máquina; Swarm solo la ubica donde hay memoria |
| MySQL con 1 réplica, `placement: node.labels.rl.db == true` | La base queda siempre en el nodo que tiene su volumen (no se pierden datos al reprogramar) |
| MySQL con `endpoint_mode: dnsrr` | Una sola réplica: se resuelve directo a su contenedor, sin IP virtual |
| Red `overlay` `backend` | Las réplicas de los distintos nodos se comunican con MySQL por nombre (`mysql:3306`) |
| **Secretos de Swarm** (`db_password`, `jwt_secret`, `internal_api_key`) | Las claves no están en la imagen ni en el repositorio: quedan cifradas en el Swarm y se montan como archivos en `/run/secrets`, que Spring lee con `configtree` |
| Imagen etiquetada con el hash del commit | Cada despliegue es trazable y se puede volver a cualquier versión |

### Scripts (`swarm/`)

| Script | Qué hace |
|---|---|
| `init-manager.sh [ip-privada]` | Inicia el Swarm en este nodo (queda como **manager**) y lo marca con `rl.db=true` |
| `unir-worker.sh <token> <ip-manager>` | Une este nodo al Swarm como **worker** |
| `crear-secrets.sh` | Crea los secretos si no existen (avisa si el valor cambió) |
| `desplegar-stack.sh` | Despliega o actualiza el stack y espera a que todas las réplicas respondan; detecta un rollback |
| `escalar.sh <n>` | Cambia la cantidad de réplicas y muestra en qué nodo quedó cada una |
| `estado.sh` | Nodos, servicios y réplicas del stack |
| `monitorear.sh` | Monitoreo en vivo: réplicas por nodo y CPU/memoria de los contenedores (Ctrl+C para salir) |

### Agregar nodos al clúster

**Manager (primer nodo):**
```bash
bash swarm/init-manager.sh <ip-privada-del-manager>
```

**Worker:** en el manager se obtiene el token:
```bash
docker swarm join-token -q worker
```
y en el nodo nuevo (con Docker instalado, `deploy/preparar-ec2.sh`):
```bash
sudo bash swarm/unir-worker.sh <token> <ip-privada-del-manager>
```

**Otro manager** (para tolerar la caída del manager; se recomiendan 3 en total): en el manager se obtiene el token con `docker swarm join-token -q manager` y en el nodo nuevo:
```bash
docker swarm join --token <token-manager> <ip-privada-del-manager>:2377
```

Los nodos se comunican por los puertos **2377/tcp** (administración), **7946/tcp+udp** (entre nodos) y **4789/udp** (red overlay). `deploy/aws-recursos.sh` los abre solo entre máquinas del mismo security group.

### Desplegar y escalar

```bash
bash swarm/desplegar-stack.sh
```
```bash
bash swarm/escalar.sh 4
```
```bash
bash swarm/estado.sh
```
```bash
docker stack rm solicitudes
```

Probar en un Mac/PC con Docker Desktop (un solo nodo):
```bash
docker swarm init
```
```bash
docker build -t solicitudes-service:local .
```
```bash
bash swarm/desplegar-stack.sh
```
Al terminar: `docker stack rm solicitudes` y `docker swarm leave --force`.

### Escalabilidad bajo carga (prueba con distintos escenarios)

`pruebas/carga.sh` manda muchas peticiones a la vez (`GET /mis-solicitudes` con token, que pasa por la seguridad y consulta MySQL) y muestra cuántas respondieron bien, peticiones por segundo y tiempos de respuesta (promedio, mediana, p95 y máximo).

La carga va **directo al Swarm** (`http://<ip-del-manager>:8082`) y no por el API Gateway: el gateway limita a 20 peticiones por segundo para proteger al backend, y respondería 429 antes de que el Swarm se esfuerce.

Escenarios (los secretos se cargan antes con `set -a; source ../secretos-ep3-NO-SUBIR.txt; set +a`):

| # | Réplicas | Carga | Comando |
|---|---|---|---|
| 1 | 2 | Baja: 100 peticiones, 5 a la vez | `bash pruebas/carga.sh http://<ip>:8082 100 5` |
| 2 | 2 | Alta: 1000 peticiones, 50 a la vez | `bash pruebas/carga.sh http://<ip>:8082 1000 50` |
| 3 | 4 | Alta: 1000 peticiones, 50 a la vez | en el manager `bash solicitudes-service/swarm/escalar.sh 4`, y se repite el escenario 2 |
| 4 | 2 | Se vuelve a la normalidad | `bash solicitudes-service/swarm/escalar.sh 2` |

Mientras corre la carga, en el manager se observa el efecto con `bash solicitudes-service/swarm/monitorear.sh`: en qué nodo está cada réplica y cuánta CPU y memoria usan. Con más réplicas la carga se reparte (routing mesh) y cada contenedor usa menos CPU; se comparan las peticiones por segundo y el p95 entre los escenarios 2 y 3.

## 4. Pipeline CI/CD (`.github/workflows/ci-cd.yml`)

| Job | Rama | Qué hace |
|---|---|---|
| Build y tests | `develop`, `main`, PR | `./mvnw verify` del servicio (tests con H2, sin MySQL) y de la Lambda, y guarda los jar |
| Imagen Docker y prueba con MySQL | `develop`, `main`, PR | Construye la imagen, la levanta con Compose, prueba `/actuator/health` y que no corra como root |
| Publicar imagen en Amazon ECR | `main` | Crea en AWS lo que falte (`deploy/aws-recursos.sh`: repositorio ECR, puertos del Swarm, rol de las EC2) y sube la imagen con el hash del commit |
| Cola SQS, Lambda y API Gateway | `main` | `serverless deploy` crea o actualiza la cola, la DLQ, la Lambda, SNS y el API Gateway (ver [eventos-serverless.md](eventos-serverless.md)) |
| Deploy en Docker Swarm (EC2) | `main` | Se conecta a las EC2 con EC2 Instance Connect, une el worker, despliega el stack (con la URL de la cola) y lo verifica desde internet |
| Prueba e2e | `main` | `pruebas/e2e.sh`: API Gateway → Swarm → SQS → Lambda |

### Configuración en GitHub (Settings > Secrets and variables > Actions > Secrets)

| Secreto | Valor |
|---|---|
| `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN` | De *AWS Details > AWS CLI* del Learner Lab (caducan al reiniciar el lab) |
| `JWT_SECRET` | **El mismo** en los 4 microservicios: así el token que entrega auth-service sirve aquí |
| `INTERNAL_API_KEY` | **La misma** en los 4 microservicios: así rutas y flota pueden llamar a `/api/v1/internal/**` |

Variable (pestaña **Variables**): `ALERTA_EMAIL`, el correo que recibe los avisos de la Lambda.

`JWT_SECRET` e `INTERNAL_API_KEY` deben existir **antes del primer deploy**: los secretos de Swarm no se pueden editar. Si hay que cambiarlos: `docker stack rm solicitudes`, `docker secret rm <nombre>` y volver a desplegar.

### EC2 en el Learner Lab

- Manager: nombre `solicitudes-service`, Ubuntu 24.04, t3.small, key pair `vockey`, perfil `LabInstanceProfile`, security group con 22 y 8082, Elastic IP.
- Worker: nombre `solicitudes-service-worker`, **el mismo security group** del manager.
- Solo la primera vez, en el manager: `deploy/preparar-ec2.sh` (instala Docker y agrega 1 GB de swap).
