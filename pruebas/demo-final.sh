#!/usr/bin/env bash
set -euo pipefail

RAIZ="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$RAIZ"

seccion() {
    printf '\n%s\n' "============================================================"
    printf '%s\n' "$1"
    printf '%s\n' "============================================================"
}

for puerto in 8081 8082 8083 8084; do
    curl --fail --silent --show-error "http://127.0.0.1:${puerto}/api/nodo" >/dev/null 2>&1 ||
        {
            printf 'ERROR: no responde el nodo de coordinación en el puerto %s.\n' "$puerto" >&2
            printf 'Inicie el stack con: docker compose up -d --build\n' >&2
            exit 1
        }
done

seccion "0:00-1:20 | 1/4 Venta concurrente y exclusión mutua"
printf 'Se compite por la última unidad; se espera una confirmación y un rechazo por falta de stock.\n'
printf 'Exponer: ambos nodos piden acceso al mismo recurso; el permiso serializa la sección crítica.\n'
python3 pruebas/probar-ventas.py CENTRALIZADO

seccion "1:20-2:00 | 2/4 Reloj lógico Lamport"
printf 'Estado inicial de N1:\n'
antes="$(curl --fail --silent --show-error http://127.0.0.1:8081/api/nodo)"
printf '%s\n' "$antes"

ping="$(curl --fail --silent --show-error -X POST http://127.0.0.1:8081/api/ping/2)"
operacion="$(python3 -c 'import json,sys; print(json.load(sys.stdin)["operacionId"])' <<<"$ping")"
printf 'PING N1 -> N2, operación %s\n' "$operacion"

estado=""
for _ in {1..20}; do
    respuesta="$(curl --fail --silent --show-error \
        "http://127.0.0.1:8081/api/ping/${operacion}")"
    estado="$(python3 -c 'import json,sys; print(json.load(sys.stdin)["estado"])' <<<"$respuesta")"
    [[ "$estado" == "CONFIRMADO" ]] && break
    sleep 0.25
done
if [[ "$estado" != "CONFIRMADO" ]]; then
    printf 'ERROR: N1 no confirmó el PONG de N2 (estado=%s).\n' "$estado" >&2
    exit 1
fi
printf 'Resultado: %s\n' "$respuesta"
printf 'Exponer: el envío y la recepción actualizan el contador lógico de Lamport.\n'
printf 'Berkeley: mostrar la integración del equipo cuando esté disponible; esta rama solo prueba Lamport.\n'

seccion "2:00-3:00 | 3/4 Caída y elección Bully"
printf 'PENDIENTE DE INTEGRACIÓN DE MATEO: CoordinadorFijo sigue activo y no hay endpoint Bully en esta rama.\n'
printf 'No se detiene ningún nodo: hacerlo ahora dejaría el clúster sin una elección real.\n'
printf 'Cuando Bully se fusione, sustituir este aviso por la caída controlada y la comprobación de coordinador/época.\n'

seccion "3:00-4:30 | 4/4 Consenso OM(1) y nodo traidor"
printf 'Exponer: N4 propone -3; se comparan todos leales, N2 traidor y N4 traidor.\n'
python3 pruebas/probar-om1.py

seccion "4:30-5:00 | Cierre"
printf 'Concluir: consenso recomienda un ajuste, pero no escribe directamente en PostgreSQL ni en las réplicas.\n'
printf 'Revisar el estado final con: docker compose ps\n'
