#!/usr/bin/env bash
# Genera un JWT igual al que entrega auth-service (HS256, mismo JWT_SECRET), para probar
# solicitudes-service sin depender de que auth este desplegado.
# Uso: JWT_SECRET=... bash pruebas/token.sh [usuarioId] [rol]
set -euo pipefail

SECRETO="${JWT_SECRET:?falta JWT_SECRET (el mismo de auth-service)}"
USUARIO="${1:-7}"
ROL="${2:-VECINO}"
ahora=$(date +%s)

b64url() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }

cabecera=$(printf '{"alg":"HS256","typ":"JWT"}' | b64url)
datos=$(printf '{"sub":"%s","email":"vecino%s@rutalimpia.cl","rol":"%s","iat":%s,"exp":%s}' \
    "$USUARIO" "$USUARIO" "$ROL" "$ahora" "$((ahora + 3600))" | b64url)
firma=$(printf '%s.%s' "$cabecera" "$datos" | openssl dgst -sha256 -hmac "$SECRETO" -binary | b64url)

echo "$cabecera.$datos.$firma"
