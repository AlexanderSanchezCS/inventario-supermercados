#!/usr/bin/env bash
set -euo pipefail

for node in 1 2 3 4; do
  printf 'Esperando nodo %s ... ' "$node"
  listo=false
  for intento in $(seq 1 90); do
    if curl -fsS --max-time 2 "http://127.0.0.1:808${node}/api/nodo" >/dev/null 2>&1; then
      listo=true
      break
    fi
    sleep 1
  done
  if [[ "$listo" != true ]]; then echo "ERROR"; exit 1; fi
  echo "OK"
done

# Esperar a que las cuatro colas tengan un consumidor.
for node in 1 2 3 4; do
  listo=false
  for intento in $(seq 1 60); do
    if curl -fsS --max-time 2 -u inventario:inventario_dev \
      "http://127.0.0.1:15672/api/queues/%2F/inventario.nodo.${node}" 2>/dev/null | \
      python3 -c 'import json,sys; sys.exit(0 if json.load(sys.stdin).get("consumers",0)>0 else 1)' 2>/dev/null; then
      listo=true
      break
    fi
    sleep 1
  done
  if [[ "$listo" != true ]]; then
    echo "ERROR: la cola del nodo $node no tiene consumidor"; exit 1
  fi
done

for origen in 1 2 3 4; do
  destino=$((origen % 4 + 1))
  id=$(curl -fsS --max-time 5 -X POST "http://127.0.0.1:808${origen}/api/ping/${destino}" | \
    python3 -c 'import json,sys; print(json.load(sys.stdin)["operacionId"])')
  confirmado=false
  for intento in $(seq 1 30); do
    estado=$(curl -fsS --max-time 5 "http://127.0.0.1:808${origen}/api/ping/${id}" | \
      python3 -c 'import json,sys; print(json.load(sys.stdin)["estado"])')
    if [[ "$estado" == "CONFIRMADO" ]]; then confirmado=true; break; fi
    sleep 1
  done
  if [[ "$confirmado" != true ]]; then
    echo "N${origen} -> N${destino}: ERROR (sin PONG, op=$id)"
    exit 1
  fi
  echo "N${origen} -> N${destino}: CONFIRMADO (op=$id)"
done

echo "4/4 intercambios PING/PONG confirmados"
