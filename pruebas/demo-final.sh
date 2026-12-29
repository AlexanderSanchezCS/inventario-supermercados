#!/usr/bin/env bash
set -euo pipefail

RAIZ="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$RAIZ"

seccion() {
    printf '\n%s\n' "============================================================"
    printf '%s\n' "$1"
    printf '%s\n' "============================================================"
}

limite_etapa() {
    local segundos="$1"
    shift
    timeout --signal=INT --kill-after=5s "${segundos}s" "$@"
}

relojes_virtuales() {
    local nodo puerto datos
    for nodo in 1 2 3 4; do
        puerto=$((8080 + nodo))
        datos="$(curl --fail --silent --show-error --max-time 1 \
            "http://127.0.0.1:${puerto}/api/reloj")"
        python3 -c 'import json,sys; d=json.load(sys.stdin); print(
            "N{} horaVirtualMs={} desfaseMs={} lamport={}".format(
                d["nodoId"], d["horaVirtualMs"], d["desfaseMs"], d["lamport"]))' \
            <<<"$datos"
    done
}

for puerto in 8081 8082 8083 8084; do
    curl --fail --silent --show-error --max-time 1 \
        "http://127.0.0.1:${puerto}/api/nodo" >/dev/null 2>&1 ||
        {
            printf 'ERROR: no responde el nodo de coordinación en el puerto %s.\n' "$puerto" >&2
            printf 'Inicie el stack con: docker compose up -d --build\n' >&2
            exit 1
        }
done
command -v timeout >/dev/null || {
    printf 'ERROR: se requiere el comando timeout (coreutils) para limitar la demo a cinco minutos.\n' >&2
    exit 1
}

printf 'Demostración final: duración prevista 3-4 minutos; límites por etapa la mantienen bajo 5:00.\n'

seccion "0:00-1:05 | 1/4 Venta concurrente y exclusión mutua"
printf 'Se compite por la última unidad; se espera una confirmación y un rechazo por falta de stock.\n'
printf 'Exponer: ambos nodos piden acceso al mismo recurso; el permiso serializa la sección crítica.\n'
limite_etapa 65 python3 pruebas/probar-ventas.py CENTRALIZADO

seccion "1:05-2:00 | 2/4 Relojes Lamport y Berkeley"
printf 'Estado inicial de N1:\n'
antes="$(curl --fail --silent --show-error --max-time 1 http://127.0.0.1:8081/api/nodo)"
printf '%s\n' "$antes"

ping="$(curl --fail --silent --show-error --max-time 1 \
    -X POST http://127.0.0.1:8081/api/ping/2)"
operacion="$(python3 -c 'import json,sys; print(json.load(sys.stdin)["operacionId"])' <<<"$ping")"
printf 'PING N1 -> N2, operación %s\n' "$operacion"

estado=""
for _ in {1..10}; do
    respuesta="$(curl --fail --silent --show-error --max-time 1 \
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

printf 'Relojes virtuales antes de Berkeley (N1..N4):\n'
relojes_virtuales
estado_eleccion="$(curl --fail --silent --show-error --max-time 1 \
    http://127.0.0.1:8081/api/eleccion)"
coordinador="$(python3 -c 'import json,sys; print(json.load(sys.stdin)["coordinador"])' \
    <<<"$estado_eleccion")"
if [[ ! "$coordinador" =~ ^[1-4]$ ]]; then
    printf 'ERROR: coordinador inválido en /api/eleccion: %s\n' "$estado_eleccion" >&2
    exit 1
fi

url_berkeley="http://127.0.0.1:$((8080 + coordinador))/api/berkeley/sincronizar"
respuesta_berkeley=""
for _ in {1..5}; do
    respuesta_http="$(curl --silent --show-error --max-time 3 --write-out $'\n%{http_code}' \
        -X POST "$url_berkeley")"
    codigo_http="${respuesta_http##*$'\n'}"
    respuesta_berkeley="${respuesta_http%$'\n'*}"
    if [[ "$codigo_http" == "200" ]]; then
        break
    elif [[ "$codigo_http" == "409" ]]; then
        sleep 0.5
    else
        printf 'ERROR: Berkeley respondió HTTP %s: %s\n' "$codigo_http" "$respuesta_berkeley" >&2
        exit 1
    fi
done
if [[ "$codigo_http" != "200" ]]; then
    printf 'ERROR: no se pudo iniciar una ronda manual de Berkeley (HTTP %s).\n' "$codigo_http" >&2
    exit 1
fi
printf 'Resultado de la ronda de Berkeley:\n%s\n' "$respuesta_berkeley"
printf 'Relojes virtuales después de Berkeley (N1..N4):\n'
relojes_virtuales

seccion "2:00-3:45 | 3/4 Caída del coordinador y elección Bully"
printf 'Primero se prueba la operación pausada y el rechazo del permiso de época anterior.\n'
limite_etapa 70 python3 pruebas/probar-coordinador-caido.py
printf '\nDespués se mide detección, convergencia y mensajes con una caída de líder.\n'
limite_etapa 70 python3 pruebas/probar-eleccion.py --repeticiones 1

seccion "3:45-4:45 | 4/4 Consenso OM(1) y nodo traidor"
printf 'Exponer: N4 propone -3; se comparan todos leales, N2 traidor y N4 traidor.\n'
limite_etapa 15 python3 pruebas/probar-om1.py

seccion "4:45-5:00 | Cierre"
printf 'Concluir: el ajuste acordado por OM(1) se aplica mediante exclusión mutua, fencing y Outbox; nunca se escribe directo en PostgreSQL ni en las réplicas.\n'
printf 'Revisar el estado final con: docker compose ps\n'
