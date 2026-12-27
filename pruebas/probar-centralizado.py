#!/usr/bin/env python3
"""Prueba real de concurrencia del servidor centralizado sobre cuatro nodos."""
import concurrent.futures
import json
import time
import urllib.parse
import urllib.request
import uuid
from collections import Counter

NODOS = (1, 2, 3, 4)
COORDINADOR = 4
RECURSO = "SKU-001:S1-" + uuid.uuid4().hex[:8]
DURACION_MS = 750


def api(nodo, ruta, cuerpo=None):
    datos = None if cuerpo is None else json.dumps(cuerpo).encode()
    req = urllib.request.Request(
        f"http://127.0.0.1:{8080+nodo}/api/centralizado/{ruta}",
        data=datos, headers={"Content-Type": "application/json"}
    )
    with urllib.request.urlopen(req, timeout=5) as respuesta:
        return json.load(respuesta)


def enviar(nodo):
    resultado = api(nodo, "solicitudes", {
        "recurso": RECURSO, "duracionMs": DURACION_MS
    })
    print(f"N{nodo} REQUEST op={resultado['operacionId']}", flush=True)
    return nodo, resultado["operacionId"]


def verificar(condicion, mensaje):
    if not condicion:
        raise RuntimeError(mensaje)


print(f"Recurso comun: {RECURSO}")
# Los cuatro POST salen en paralelo; todo permiso se concede por RabbitMQ.
with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
    solicitudes = list(pool.map(enviar, NODOS))

pendientes = dict(solicitudes)
terminadas = []
limite = time.monotonic() + 30
while pendientes and time.monotonic() < limite:
    for nodo, operacion_id in list(pendientes.items()):
        estado = api(nodo, f"solicitudes/{operacion_id}")
        verificar(estado["estado"] != "ERROR", f"Operacion fallida: {estado}")
        if estado["estado"] == "LIBERADO":
            terminadas.append(estado)
            del pendientes[nodo]
    if pendientes:
        time.sleep(0.2)
verificar(not pendientes, f"Operaciones pendientes de permiso/liberacion: {pendientes}")

# Verificar tiempos de ejecución de las secciones críticas.
# Los cuatro contenedores comparten el reloj físico del mismo host.
ordenadas = sorted(terminadas, key=lambda op: op["inicioMs"])
for op in ordenadas:
    verificar(op["inicioMs"] <= op["finMs"], "Intervalo invalido")
    print(f"N{op['nodo']} LIBERADO "
          f"inicio={op['inicioMs']} fin={op['finMs']} "
          f"duracion={op['finMs']-op['inicioMs']} ms")
for anterior, siguiente in zip(ordenadas, ordenadas[1:]):
    verificar(anterior["finMs"] <= siguiente["inicioMs"],
              "Secciones criticas superpuestas")

# RELEASE publicado no significa aún recibido: esperar auditoría de N4.
ruta = "auditoria?" + urllib.parse.urlencode({"recurso": RECURSO})
limite = time.monotonic() + 10
while True:
    eventos = api(COORDINADOR, ruta)
    if sum(e["tipo"] == "RELEASE" for e in eventos) == len(NODOS):
        break
    verificar(time.monotonic() < limite, "El coordinador no recibió todos los RELEASE")
    time.sleep(0.2)

conteos = Counter(e["tipo"] for e in eventos)
verificar(conteos == {"REQUEST": 4, "GRANT": 4, "RELEASE": 4},
          f"Conteos inesperados: {conteos}")
activo = None
solicitadas = set()
liberadas = set()
esperadas = {op_id for _, op_id in solicitudes}
for evento in eventos:
    tipo, op = evento["tipo"], evento["operacionId"]
    if tipo == "REQUEST":
        verificar(op in esperadas and op not in solicitadas, "REQUEST desconocido o repetido")
        solicitadas.add(op)
    elif tipo == "GRANT":
        verificar(activo is None and op in solicitadas and op not in liberadas,
                  "GRANT superpuesto o invalido")
        activo = op
    elif tipo == "RELEASE":
        verificar(activo == op, "RELEASE de otra operacion")
        liberadas.add(op)
        activo = None
    print(f"{evento['secuencia']:02d} {tipo:7s} N{evento['nodo']} op={op}")

verificar(activo is None and liberadas == esperadas, "Faltan liberaciones")
print("RESULTADO: 4/4 operaciones completadas; sin superposicion de secciones criticas.")
print("Mensajes del protocolo registrados: REQUEST=4, GRANT=4, RELEASE=4.")
print("Nota: esta prueba simula la seccion critica; aun no realiza descuentos de stock.")
