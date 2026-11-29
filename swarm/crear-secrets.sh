#!/usr/bin/env bash
# Crea los secretos del stack si no existen. Toman el valor de las variables de entorno
# con el mismo nombre (DB_PASSWORD, JWT_SECRET, INTERNAL_API_KEY); si no vienen, se generan al azar.
# Los secretos de Swarm no se pueden editar: si el valor cambia, se avisa como recrearlo.
set -euo pipefail

huella() { printf '%s' "$1" | { sha256sum 2>/dev/null || shasum -a 256; } | cut -c1-16; }

crear() {
    local nombre="$1" valor="${2:-}"
    if docker secret inspect "$nombre" > /dev/null 2>&1; then
        if [ -n "$valor" ]; then
            local actual
            actual=$(docker secret inspect "$nombre" --format '{{index .Spec.Labels "huella"}}')
            if [ -n "$actual" ] && [ "$actual" != "$(huella "$valor")" ]; then
                echo "AVISO: el secreto $nombre del Swarm tiene otro valor. Para cambiarlo:" >&2
                echo "  docker stack rm solicitudes && docker secret rm $nombre  (y volver a desplegar)" >&2
            fi
        fi
        echo "secreto $nombre: ya existe"
        return
    fi
    [ -n "$valor" ] || valor="$(openssl rand -hex 32)"
    printf '%s' "$valor" | docker secret create --label "huella=$(huella "$valor")" "$nombre" - > /dev/null
    echo "secreto $nombre: creado"
}

crear db_password "${DB_PASSWORD:-}"
crear jwt_secret "${JWT_SECRET:-}"
crear internal_api_key "${INTERNAL_API_KEY:-}"
