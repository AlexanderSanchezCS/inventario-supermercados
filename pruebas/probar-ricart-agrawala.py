#!/usr/bin/env python3
"""Prueba distribuida de Ricart y Agrawala con cuatro procesos independientes."""
import concurrent.futures
import json
import time
import urllib.parse
import urllib.request
import uuid
from collections import Counter

NODOS = (1, 2, 3, 4)
RECURSO = "SKU-001:S1-" + uuid.uuid4().hex[:8]
DURACION_MS = 750


def api(nodo, ruta, cuerpo=None):
    datos = None if cuerpo is None else json.dumps(cuerpo).encode()
    req = urllib.request.Request(
        f"http://127.0.0.1:{8080+nodo}/api/ricart-agrawala/{ruta}",
        data=datos, headers={"Content-Type": "application/json"}
    )
    with urllib.request.urlopen(req, timeout=5) as respuesta:
        return json.load(respuesta)


def verificar(condicion, mensaje):
    if not condicion:
        raise RuntimeError(mensaje)


def enviar(nodo):
    op = api(nodo, "solicitudes", {"recurso": RECURSO, "duracionMs": DURACION_MS})
    print(f"N{nodo} REQUEST op={op['operacionId']} prioridad={op['prioridad']}",
          flush=True)
    return nodo, op["operacionId"]


print(f"Recurso comun: {RECURSO}")
with concurrent.futures.ThreadPoolExecutor(max_workers=len(NODOS)) as pool:
    solicitudes = dict(pool.map(enviar, NODOS))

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
verificar(not pendientes, f"Operaciones pendientes de respuestas: {pendientes}")

ordenadas = sorted(terminadas, key=lambda op: op["inicioMs"])
for op in ordenadas:
    verificar(op["inicioMs"] <= op["finMs"], "Intervalo invalido")
    print(f"N{op['nodo']} LIBERADO prioridad={op['prioridad']} "
          f"inicio={op['inicioMs']} fin={op['finMs']} "
          f"duracion={op['finMs']-op['inicioMs']} ms")
# Valido porque los contenedores comparten el reloj físico del host.
for anterior, siguiente in zip(ordenadas, ordenadas[1:]):
    verificar(anterior["finMs"] <= siguiente["inicioMs"],
              "Secciones criticas superpuestas")

ruta = "auditoria?" + urllib.parse.urlencode({"recurso": RECURSO})
eventos = []
for nodo in NODOS:
    auditoria = api(nodo, ruta)
    eventos.extend(auditoria)
    conteos_locales = Counter(e["tipo"] for e in auditoria)
    print(f"N{nodo}: REQUEST enviados={conteos_locales['REQUEST_ENVIADO']}, "
          f"REPLY enviados={conteos_locales['REPLY_ENVIADO']}, "
          f"diferidos={conteos_locales['DIFERIDO']}")

conteos = Counter(e["tipo"] for e in eventos)
esperado_por_tipo = len(NODOS) * (len(NODOS)-1)
for tipo in ("REQUEST_ENVIADO", "REQUEST_RECIBIDO", "REPLY_ENVIADO", "REPLY_RECIBIDO"):
    verificar(conteos[tipo] == esperado_por_tipo, f"{tipo}: {conteos[tipo]} != {esperado_por_tipo}")
for tipo in ("ENTRA", "SALE"):
    verificar(conteos[tipo] == len(NODOS), f"Conteo incorrecto: {tipo}")

# Cada permiso debe corresponder a la operación y a todos los pares.
for nodo, op_id in solicitudes.items():
    otros = set(NODOS) - {nodo}
    req = [e for e in eventos if e["tipo"] == "REQUEST_ENVIADO" and e["operacionId"] == op_id]
    rep = [e for e in eventos if e["tipo"] == "REPLY_RECIBIDO" and e["operacionId"] == op_id]
    verificar({e["destino"] for e in req} == otros and len(req) == len(otros),
              "Difusion incompleta")
    verificar({e["origen"] for e in rep} == otros and len(rep) == len(otros),
              "Permisos incompletos o duplicados")
    verificar(len({e["prioridad"] for e in req}) == 1, "Prioridad de solicitud inconsistente")

print("RESULTADO: 4/4 operaciones completadas; sin superposicion de secciones criticas.")
print(f"Mensajes del protocolo: REQUEST={conteos['REQUEST_ENVIADO']}, "
      f"REPLY={conteos['REPLY_ENVIADO']}, "
      f"TOTAL={conteos['REQUEST_ENVIADO']+conteos['REPLY_ENVIADO']}.")
print("Nota: las respuestas diferidas se envian tras salir; no existe mensaje RELEASE.")
