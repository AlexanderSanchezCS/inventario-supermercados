#!/usr/bin/env python3
"""Verifica el reloj de Lamport en los logs de los cuatro nodos de coordinación.

Analiza las líneas ENVIO y RECEPCION de MensajeriaService:
  - En cada RECEPCION: lamportLocal > lamportRemoto (condición de reloj).
  - En cada nodo las marcas locales nunca retroceden: como cada evento incrementa el
    reloj de forma atómica, ninguna marca local puede repetirse en una misma ejecución.

Varios hilos de un nodo pueden escribir el log en distinto orden del que tomaron la
marca; esas líneas fuera de orden se informan como advertencia, no como error.

Uso: python3 pruebas/probar-lamport.py [--pings N] [--sin-trafico] [--desde 10m]
"""
import argparse
import itertools
import json
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request
from collections import Counter, defaultdict

NODOS = (1, 2, 3, 4)
SERVICIOS = [f"nodo{n}" for n in NODOS]

ENVIO = re.compile(r"ENVIO (?P<alg>\S+) (?P<tipo>\S+) N(?P<origen>\d+) -> N(?P<destino>\d+) "
                   r"op=\S+ lamport=(?P<marca>\d+)")
RECEPCION = re.compile(r"RECEPCION (?P<alg>\S+) (?P<tipo>\S+) N(?P<origen>\d+) -> N(?P<destino>\d+) "
                       r"op=\S+ lamportRemoto=(?P<remota>\d+) lamportLocal=(?P<local>\d+)")
PREFIJO = re.compile(r"^(?P<contenedor>[\w.-]+)\s+\|")
INICIO = "Started NodoApplication"


def api(nodo, ruta, metodo="GET"):
    req = urllib.request.Request(f"http://127.0.0.1:{8080+nodo}/api/{ruta}",
                                 data=b"" if metodo == "POST" else None, method=metodo)
    with urllib.request.urlopen(req, timeout=5) as respuesta:
        return json.load(respuesta)


def generar_trafico(rondas):
    """Envía PING entre todos los pares de nodos y espera los PONG."""
    pendientes = {}
    for _ in range(rondas):
        for origen, destino in itertools.permutations(NODOS, 2):
            r = api(origen, f"ping/{destino}", "POST")
            pendientes[r["operacionId"]] = origen
    print(f"Trafico generado: {len(pendientes)} PING")
    limite = time.monotonic() + 15
    while pendientes and time.monotonic() < limite:
        for op, origen in list(pendientes.items()):
            if api(origen, f"ping/{op}")["estado"] == "CONFIRMADO":
                del pendientes[op]
        if pendientes:
            time.sleep(0.2)
    if pendientes:
        print(f"ADVERTENCIA: {len(pendientes)} PING sin PONG")
    time.sleep(1)  # margen para que los logs se escriban


def leer_logs(desde):
    comando = ["docker", "compose", "logs", "--no-color"]
    if desde:
        comando += ["--since", desde]
    salida = subprocess.run(comando + SERVICIOS, check=True, capture_output=True, text=True)
    return salida.stdout.splitlines()


def analizar(lineas):
    por_nodo = Counter()
    por_algoritmo = Counter()
    violaciones = []
    desordenadas = 0
    # Estado por contenedor: se reinicia cuando el proceso arranca (el reloj vuelve a 0).
    vistas = defaultdict(set)
    ultima = defaultdict(int)
    ejecucion = Counter()
    revisados = 0

    for linea in lineas:
        prefijo = PREFIJO.match(linea)
        contenedor = prefijo.group("contenedor") if prefijo else "?"
        if INICIO in linea:
            ejecucion[contenedor] += 1
            vistas[contenedor].clear()
            ultima[contenedor] = 0
            continue

        if m := ENVIO.search(linea):
            nodo, marca = int(m["origen"]), int(m["marca"])
        elif m := RECEPCION.search(linea):
            nodo, marca = int(m["destino"]), int(m["local"])
            remota = int(m["remota"])
            if marca <= remota:
                violaciones.append(f"N{nodo} RECEPCION {m['alg']} {m['tipo']} desde N{m['origen']}: "
                                   f"lamportLocal={marca} <= lamportRemoto={remota}")
        else:
            continue

        revisados += 1
        por_nodo[nodo] += 1
        por_algoritmo[m["alg"]] += 1
        if marca in vistas[contenedor]:
            violaciones.append(f"N{nodo} marca local repetida {marca} (el reloj retrocedio)")
        vistas[contenedor].add(marca)
        if marca < ultima[contenedor]:
            desordenadas += 1
        ultima[contenedor] = max(ultima[contenedor], marca)

    return revisados, por_nodo, por_algoritmo, violaciones, desordenadas, ejecucion


def main():
    parser = argparse.ArgumentParser(description="Verifica el orden causal de Lamport en los logs")
    parser.add_argument("--pings", type=int, default=1,
                        help="rondas de PING entre todos los pares (por defecto 1)")
    parser.add_argument("--sin-trafico", action="store_true", help="solo analizar los logs existentes")
    parser.add_argument("--desde", help="analizar solo logs recientes, p. ej. 10m (docker compose logs --since)")
    args = parser.parse_args()

    if not args.sin_trafico and args.pings > 0:
        try:
            generar_trafico(args.pings)
        except (urllib.error.URLError, OSError) as e:
            print(f"ERROR: no se pudo generar trafico ({e}). ¿Estan levantados los nodos?")
            return 1

    try:
        lineas = leer_logs(args.desde)
    except (subprocess.CalledProcessError, FileNotFoundError) as e:
        print(f"ERROR: no se pudieron leer los logs de docker compose ({e})")
        return 1

    revisados, por_nodo, por_algoritmo, violaciones, desordenadas, ejecucion = analizar(lineas)

    print("\nMensajes revisados por nodo:")
    for nodo in NODOS:
        print(f"  N{nodo}: {por_nodo[nodo]}")
    print("Mensajes revisados por algoritmo:")
    for algoritmo, cantidad in sorted(por_algoritmo.items()):
        print(f"  {algoritmo}: {cantidad}")
    reinicios = {c: n - 1 for c, n in ejecucion.items() if n > 1}
    if reinicios:
        print(f"Reinicios detectados (el reloj vuelve a 0 y se analiza por separado): {reinicios}")
    if desordenadas:
        print(f"ADVERTENCIA: {desordenadas} lineas registradas fuera de orden por hilos concurrentes "
              "(marcas unicas: el reloj no retrocedio)")

    print(f"Violaciones: {len(violaciones)}")
    for v in violaciones[:20]:
        print(f"  {v}")
    if len(violaciones) > 20:
        print(f"  ... y {len(violaciones) - 20} mas")

    if revisados == 0:
        print("ERROR: no se encontraron lineas ENVIO/RECEPCION en los logs")
        return 1
    if violaciones:
        print(f"ERROR: {len(violaciones)} violaciones del reloj de Lamport en {revisados} mensajes")
        return 1
    print(f"OK: orden causal respetado en {revisados} mensajes")
    return 0


if __name__ == "__main__":
    sys.exit(main())
