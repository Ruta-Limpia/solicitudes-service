#!/usr/bin/env bash
# Prueba de punta a punta:
#
#   vecino -> API Gateway (HTTPS) -> solicitudes-service (Swarm) -> MySQL
#                                            |
#                                            +-> SQS -> Lambda "avisos" -> SNS (correo)
#   rutas  -> /api/v1/internal (red interna, no pasa por el API Gateway)
#
# Uso: JWT_SECRET=... INTERNAL_API_KEY=... bash pruebas/e2e.sh <url-api-gateway> [url-interna]
#   url-interna: http://<ip-del-swarm>:8082, para simular la llamada de rutas (cambio de estado)
# Si hay credenciales de AWS, tambien revisa en CloudWatch que la Lambda haya mandado los avisos.
set -euo pipefail

API="${1:?falta la URL del API Gateway}"; API="${API%/}"
INTERNO="${2:-}"; INTERNO="${INTERNO%/}"
: "${JWT_SECRET:?falta JWT_SECRET}"
LOG_LAMBDA="${LOG_LAMBDA:-/aws/lambda/rl-solicitudes-eventos-prod-avisos}"
DIR="$(cd "$(dirname "$0")" && pwd)"
inicio_ms=$(( $(date +%s) * 1000 ))
fecha=$(date -v+3d +%F 2> /dev/null || date -d '+3 days' +%F)
errores=0
tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT

ok()    { echo "  OK    $1"; }
falla() { echo "  FALLA $1" >&2; errores=$((errores + 1)); }

# pedir <metodo> <url> [json] [token] [clave-interna]: deja $codigo y $cuerpo
pedir() {
    local args=(-s -o "$tmp" -w '%{http_code}' -X "$1" --max-time 20)
    [ -n "${3:-}" ] && args+=(-H 'Content-Type: application/json' -d "$3")
    [ -n "${4:-}" ] && args+=(-H "Authorization: Bearer $4")
    [ -n "${5:-}" ] && args+=(-H "X-Internal-Key: $5")
    codigo=$(curl "${args[@]}" "$2" || echo 000)
    cuerpo=$(cat "$tmp" 2> /dev/null || true)
}
esperar() { # descripcion codigo-esperado
    if [ "$codigo" = "$2" ]; then ok "$1 ($codigo)"; else falla "$1: se esperaba $2 y llego $codigo ${cuerpo:0:200}"; fi
}
campo() { sed -n "s/.*\"$1\":\"\{0,1\}\([^\",}]*\).*/\1/p" <<< "$cuerpo"; }

token=$(bash "$DIR/token.sh" 7)
token_otro=$(bash "$DIR/token.sh" 8)

echo "== API Gateway: $API"
if [[ "$API" == https://* ]]; then ok "la entrada publica es HTTPS"; else falla "la URL no es HTTPS"; fi

pedir GET "$API/actuator/health"
esperar "health a traves del API Gateway" 200

pedir PATCH "$API/api/v1/internal/solicitudes/1/estado" '{"estado":"ASIGNADA"}' "" "${INTERNAL_API_KEY:-x}"
esperar "la ruta interna no esta publicada en el API Gateway" 404

echo "== Seguridad"
pedir GET "$API/api/v1/solicitudes/mis-solicitudes"
esperar "sin token" 401
pedir GET "$API/api/v1/solicitudes/mis-solicitudes" "" "${token%?}x"
esperar "token con firma alterada" 401

echo "== Flujo del vecino"
pedir POST "$API/api/v1/solicitudes" '{"direccion":"Av. Siempre Viva 742","comuna":"Maipú","tipoResiduo":"VIDRIO"}' "$token"
esperar "solicitud incompleta" 400

pedir POST "$API/api/v1/solicitudes" "{\"direccion\":\"Av. Siempre Viva 742\",\"comuna\":\"Maipú\",\"tipoResiduo\":\"VIDRIO\",\"fechaPreferida\":\"$fecha\",\"bloqueHorario\":\"MANANA\",\"observaciones\":\"Prueba e2e\"}" "$token"
esperar "crear solicitud" 201
id=$(campo id); folio=$(campo folio)
if [[ "$folio" =~ ^RL-[0-9]{8}-[0-9]{6}$ ]]; then ok "folio de recepcion $folio"; else falla "folio invalido '$folio'"; fi
if [ "$(campo estado)" = PENDIENTE ]; then ok "queda PENDIENTE"; else falla "no quedo PENDIENTE"; fi

pedir GET "$API/api/v1/solicitudes/$id" "" "$token"
esperar "consultar por id" 200
pedir GET "$API/api/v1/solicitudes/folio/$folio" "" "$token"
esperar "consultar por folio" 200
pedir GET "$API/api/v1/solicitudes/mis-solicitudes" "" "$token"
esperar "mis solicitudes" 200
if grep -q "$folio" <<< "$cuerpo"; then ok "aparece en mis solicitudes"; else falla "no aparece en mis solicitudes"; fi
pedir GET "$API/api/v1/solicitudes/$id" "" "$token_otro"
esperar "otro vecino no la ve" 404

echo "== Editar y cancelar (CRUD del vecino)"
pedir POST "$API/api/v1/solicitudes" "{\"direccion\":\"Av. Pajaritos 1234\",\"comuna\":\"Maipú\",\"tipoResiduo\":\"PLASTICO\",\"fechaPreferida\":\"$fecha\",\"bloqueHorario\":\"TARDE\"}" "$token"
esperar "crear una segunda solicitud" 201
id2=$(campo id)
pedir PUT "$API/api/v1/solicitudes/$id2" "{\"direccion\":\"Av. Pajaritos 1500\",\"comuna\":\"Maipú\",\"tipoResiduo\":\"METAL\",\"fechaPreferida\":\"$fecha\",\"bloqueHorario\":\"MANANA\"}" "$token"
esperar "editar la solicitud PENDIENTE" 200
if [ "$(campo tipoResiduo)" = METAL ]; then ok "quedo guardado el cambio (METAL)"; else falla "no se guardo la edicion"; fi
pedir PUT "$API/api/v1/solicitudes/$id2" "{\"direccion\":\"\",\"comuna\":\"Maipú\"}" "$token"
esperar "editar con datos incompletos" 400
pedir DELETE "$API/api/v1/solicitudes/$id2" "" "$token_otro"
esperar "otro vecino no puede cancelarla" 404
pedir DELETE "$API/api/v1/solicitudes/$id2" "" "$token"
esperar "cancelar la solicitud (eliminacion logica)" 204
pedir GET "$API/api/v1/solicitudes/$id2" "" "$token"
if [ "$(campo estado)" = CANCELADA ]; then ok "sigue en la base como CANCELADA"; else falla "no quedo CANCELADA"; fi
pedir DELETE "$API/api/v1/solicitudes/$id2" "" "$token"
esperar "cancelar de nuevo no se permite" 409

echo "== Varias peticiones a la vez (reparto entre replicas del Swarm)"
codigos=$(for _ in $(seq 1 20); do
    curl -s -o /dev/null -w '%{http_code}\n' --max-time 20 -H "Authorization: Bearer $token" \
        "$API/api/v1/solicitudes/mis-solicitudes" &
done; wait)
correctas=$(grep -c '^200$' <<< "$codigos" || true)
if [ "$correctas" = 20 ]; then ok "20 peticiones en paralelo respondieron 200"; else falla "solo $correctas de 20 respondieron 200"; fi

if [ -n "$INTERNO" ] && [ -n "${INTERNAL_API_KEY:-}" ]; then
    echo "== Cambio de estado interno (como lo hace rutas): $INTERNO"
    pedir PATCH "$INTERNO/api/v1/internal/solicitudes/$id/estado" '{"estado":"ASIGNADA","camionId":1}' "" "clave-equivocada"
    esperar "clave interna equivocada" 403
    pedir PATCH "$INTERNO/api/v1/internal/solicitudes/$id/estado" '{"estado":"ASIGNADA","camionId":1}' "" "$INTERNAL_API_KEY"
    esperar "PENDIENTE -> ASIGNADA" 200
    pedir PATCH "$INTERNO/api/v1/internal/solicitudes/$id/estado" '{"estado":"FALLIDA","motivoFallo":"Nadie en el domicilio"}' "" "$INTERNAL_API_KEY"
    esperar "ASIGNADA -> FALLIDA" 200
    pedir PATCH "$INTERNO/api/v1/internal/solicitudes/$id/estado" '{"estado":"RETIRADA"}' "" "$INTERNAL_API_KEY"
    esperar "FALLIDA -> RETIRADA no se permite" 409
    pedir GET "$API/api/v1/solicitudes/$id" "" "$token"
    if [ "$(campo estado)" = FALLIDA ]; then ok "el vecino ve su solicitud FALLIDA"; else falla "el vecino no ve el estado FALLIDA"; fi
    pedir GET "$API/api/v1/solicitudes/$id/historial" "" "$token"
    esperar "historial de estados" 200
    cambios=$(grep -o '"estadoNuevo"' <<< "$cuerpo" | wc -l | tr -d ' ')
    if [ "$cambios" = 3 ]; then ok "el historial tiene los 3 cambios (PENDIENTE, ASIGNADA, FALLIDA)"; else falla "el historial tiene $cambios cambios y se esperaban 3"; fi
fi

echo "== Productor y consumidor (SQS -> Lambda -> SNS)"
if ! command -v aws > /dev/null || ! aws sts get-caller-identity > /dev/null 2>&1; then
    echo "  --    sin credenciales de AWS: no se revisan los logs de la Lambda"
else
    # el CLI puede devolver varias paginas (un numero por pagina), por eso se suman
    buscar() {
        aws logs filter-log-events --log-group-name "$LOG_LAMBDA" --start-time "$inicio_ms" \
            --filter-pattern "\"$1\"" --query 'length(events)' --output text 2> /dev/null \
            | awk '{ for (i = 1; i <= NF; i++) if ($i ~ /^[0-9]+$/) total += $i } END { print total + 0 }'
    }
    creada=0 fallida=0
    for _ in $(seq 1 24); do
        [ "$creada" -gt 0 ] || creada=$(buscar "AVISO solicitud creada folio=$folio ")
        [ -z "$INTERNO" ] || [ "$fallida" -gt 0 ] || fallida=$(buscar "AVISO retiro fallido folio=$folio ")
        [ "$creada" -gt 0 ] && { [ -z "$INTERNO" ] || [ "$fallida" -gt 0 ]; } && break
        sleep 5
    done
    if [ "$creada" -gt 0 ]; then ok "la Lambda aviso la solicitud nueva $folio"; else falla "la Lambda no aviso la solicitud nueva"; fi
    if [ -n "$INTERNO" ]; then
        if [ "$fallida" -gt 0 ]; then ok "la Lambda aviso el retiro fallido"; else falla "la Lambda no aviso el retiro fallido"; fi
    fi
fi

echo
if [ "$errores" -eq 0 ]; then
    echo "Prueba e2e correcta"
else
    echo "Prueba e2e con $errores error(es)" >&2
    exit 1
fi
