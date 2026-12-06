#!/usr/bin/env bash
# Monitoreo en vivo del servicio en el Swarm (se corre en el manager, Ctrl+C para salir):
#   - en qué nodo está cada réplica y su estado
#   - CPU y memoria de los contenedores de este nodo
# Uso: bash swarm/monitorear.sh [segundos-entre-lecturas]
set -euo pipefail

SERVICIO="solicitudes_solicitudes-service"
CADA="${1:-3}"

while true; do
    clear
    echo "== $(date '+%H:%M:%S')  réplicas de $SERVICIO"
    docker service ls --filter "name=$SERVICIO" --format 'table {{.Name}}\t{{.Replicas}}'
    echo
    docker service ps "$SERVICIO" --filter desired-state=running \
        --format 'table {{.Name}}\t{{.Node}}\t{{.CurrentState}}'
    echo
    echo "== CPU y memoria de los contenedores en este nodo ($(hostname))"
    docker stats --no-stream --format 'table {{.Name}}\t{{.CPUPerc}}\t{{.MemUsage}}' \
        | grep -E 'NAME|solicitudes' || true
    sleep "$CADA"
done
