#!/usr/bin/env bash
# Muestra el estado del cluster y del stack.
set -euo pipefail

echo "== Nodos"
docker node ls
echo
echo "== Servicios del stack"
docker stack services solicitudes
echo
echo "== Replicas de solicitudes-service"
docker service ps solicitudes_solicitudes-service --filter desired-state=running \
    --format 'table {{.Name}}\t{{.Node}}\t{{.CurrentState}}'
