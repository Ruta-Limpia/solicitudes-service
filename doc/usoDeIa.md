# Uso de IA · José Gálvez (solicitudes-service)

**Asignatura:** JVY0101 · Evaluación Parcial 3
**Proyecto:** RutaLimpia · ms solicitudes-service

Usé **Claude Code** (Claude, de Anthropic) como apoyo durante todo el proyecto. En la EP2 me ayudó a armar el microservicio por partes y a entender lo que iba haciendo. En la EP3 lo usé sobre todo para la infraestructura (Docker, Swarm, GitHub Actions y AWS), porque era lo que menos dominaba. La IA me proponía el código o los pasos, y yo los revisaba, los probaba y decidía qué quedaba.

## Etapas en que la usé

| Etapa | Apoyo de la IA | Lo que hice yo |
|---|---|---|
| Microservicio (EP2) | Base de cada capa: entidad, repository, DTOs, mapper, service, controller y seguridad con JWT | Lo pedí clase por clase para entender cada una; ajusté cosas como dejar las fechas en el service en vez de `@PrePersist`; documenté con Swagger y probé con Postman |
| Revisión del kit de la EP3 | Comparar el kit que preparó Daniel con la rúbrica | Decidí aplicarlo en solicitudes y ver qué faltaba para mi parte (cola, Lambda y API Gateway) |
| Docker y Swarm | Base del Dockerfile, del `docker-compose.yml`, del `docker-stack.yml` y de los scripts del clúster | Levanté todo en local y en un Swarm de prueba en mi equipo; creé las 2 EC2 (manager y worker) con su security group, y probé el escalado a 4 réplicas |
| Pipeline CI/CD | Base del workflow de GitHub Actions | Cargué en GitHub los secretos (llaves del grupo y credenciales del Learner Lab) y la variable del correo, y seguí el pipeline hasta tener los 6 jobs en verde |
| Cola, Lambda y API Gateway | Base del productor SQS, de la Lambda de avisos y del `serverless.yml` | Revisé que los eventos tuvieran sentido para el caso (avisar al coordinador de una solicitud nueva y de un retiro fallido); confirmé la suscripción del correo en SNS |
| Pruebas | Tests, script de prueba de punta a punta y colección de Postman | Corrí las pruebas en local, contra AWS y en Postman, y revisé que llegaran los dos correos |
| Git | Commits, ramas y pull requests desde mi cuenta | Revisé cada cambio antes de integrarlo a `develop` y a `main` |
| Estudio | Explicaciones de conceptos | Preparé con eso el video y la defensa |

## Prompts principales

1. *"Daniel mandó este kit, ¿está bien según la rúbrica y lo que solicita?"*
2. *"Ese JWT_SECRET y el INTERNAL_API_KEY, ¿de dónde se sacan?"*
3. *"Ese token de prueba, ¿de dónde lo sacas y cómo se valida que corresponde a un vecino si no está el auth?"*
4. *"No entiendo qué debo hacer ahora, por favor sé más claro."* (cuando tuve que crear las EC2 y cargar los secretos)
5. *"Hazme el guion del video de máximo 4 minutos para mi parte."*

## Problemas que aparecieron y cómo se resolvieron

- **El folio salía con la fecha del día siguiente.** El contenedor usaba la hora UTC; se configuró la zona horaria de Chile en la imagen.
- **Los tokens de auth no iban a servir en mi servicio.** El kit generaba una clave JWT distinta en cada EC2; acordamos usar las mismas dos claves (`JWT_SECRET` e `INTERNAL_API_KEY`) en los 4 microservicios, guardadas como secretos en GitHub.
- **El pipeline falló por Maven Central** (error 429, demasiadas descargas); se agregaron reintentos al build.
- **El primer intento de cargar las credenciales de AWS no funcionó**, porque al copiar el comando se borraba lo que tenía copiado del Learner Lab; se resolvió con un script que pide pegar el bloque.

## Cómo validé el trabajo

- Pipeline completo en verde: build y tests, imagen Docker probada con MySQL, publicación en ECR, despliegue serverless, deploy en Swarm y prueba e2e.
- Prueba de punta a punta contra AWS: entrada por el API Gateway con HTTPS, 401 sin token, creación de la solicitud con su folio, 20 peticiones en paralelo, retiro marcado como fallido y los dos correos de aviso recibidos.
- Pruebas manuales en Postman a través del API Gateway.
- Repasé el código y la configuración para poder explicarlos en el video y en la defensa.

## Cuidados

- Las claves quedaron en GitHub Secrets y en los secretos de Swarm, nunca en el código ni en la imagen; el archivo donde las guardo no se sube al repositorio.
- Las credenciales del Learner Lab son temporales y caducan solas al terminar la sesión.
- Revisé y probé los cambios antes de integrarlos.
