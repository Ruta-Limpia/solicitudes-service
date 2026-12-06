#!/usr/bin/env bash
# Prueba de carga: manda muchas peticiones a la vez a solicitudes-service y mide cómo responde.
# Sirve para comparar el servicio con distintas cantidades de réplicas en Docker Swarm.
#
# Uso: JWT_SECRET=... bash pruebas/carga.sh <url> [peticiones] [concurrencia]
#   url:          http://<ip-del-manager>:8082 (directo al Swarm; ver docs/swarm.md)
#   peticiones:   total de peticiones (por defecto 500)
#   concurrencia: cuántas van al mismo tiempo (por defecto 25)
#
# Cada petición es GET /api/v1/solicitudes/mis-solicitudes con un token de vecino:
# pasa por la seguridad JWT y consulta MySQL, como una petición real.
set -euo pipefail

URL="${1:?falta la URL, por ejemplo http://<ip-del-manager>:8082}"; URL="${URL%/}"
TOTAL="${2:-500}"
CONCURRENCIA="${3:-25}"
: "${JWT_SECRET:?falta JWT_SECRET}"
DIR="$(cd "$(dirname "$0")" && pwd)"

ahora_ms() { python3 -c 'import time; print(int(time.time() * 1000))' 2> /dev/null || echo $(( $(date +%s) * 1000 )); }

token=$(bash "$DIR/token.sh" 7)
resultados=$(mktemp)
trap 'rm -f "$resultados"' EXIT

echo "Carga: $TOTAL peticiones, $CONCURRENCIA a la vez, contra $URL"
inicio=$(ahora_ms)

# cada línea del resultado: <codigo-http> <segundos>
seq 1 "$TOTAL" | xargs -P "$CONCURRENCIA" -I{} \
    curl -s -o /dev/null --max-time 30 -w '%{http_code} %{time_total}\n' \
    -H "Authorization: Bearer $token" "$URL/api/v1/solicitudes/mis-solicitudes" >> "$resultados" || true

duracion_ms=$(( $(ahora_ms) - inicio )); [ "$duracion_ms" -gt 0 ] || duracion_ms=1

correctas=$(awk '$1 == 200' "$resultados" | wc -l | tr -d ' ')
errores=$(( TOTAL - correctas ))

# percentiles de los tiempos de respuesta (en milisegundos)
read -r promedio p50 p95 maximo < <(awk '{ print $2 * 1000 }' "$resultados" | sort -n | awk '
    { t[NR] = $1; suma += $1 }
    END {
        if (NR == 0) { print "0 0 0 0"; exit }
        printf "%.0f %.0f %.0f %.0f\n", suma / NR, t[int(NR * 0.50) > 0 ? int(NR * 0.50) : 1], t[int(NR * 0.95) > 0 ? int(NR * 0.95) : 1], t[NR]
    }')

echo
echo "  Respuestas 200:        $correctas de $TOTAL"
echo "  Errores:               $errores"
echo "  Duración total:        $(awk -v ms="$duracion_ms" 'BEGIN { printf "%.1f", ms / 1000 }') s"
echo "  Peticiones/segundo:    $(awk -v n="$TOTAL" -v ms="$duracion_ms" 'BEGIN { printf "%.1f", n * 1000 / ms }')"
echo "  Tiempo promedio:       ${promedio} ms"
echo "  Tiempo p50 (mediana):  ${p50} ms"
echo "  Tiempo p95:            ${p95} ms   (el 95% respondió en menos que esto)"
echo "  Tiempo máximo:         ${maximo} ms"
if [ "$errores" -gt 0 ]; then
    echo "  Códigos distintos de 200:"
    awk '$1 != 200 { print "    " $1 }' "$resultados" | sort | uniq -c
fi
