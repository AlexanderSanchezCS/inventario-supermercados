#!/usr/bin/env python3
"""Prueba real de Anillo de Token con cuatro procesos y un recurso común."""
import concurrent.futures
import json
import time
import urllib.parse
import urllib.request
import uuid

NODOS = (1, 2, 3, 4)
PRIMERO = NODOS[0]
RECURSO = "SKU-001:S1-" + uuid.uuid4().hex[:8]
DURACION_MS = 750
QUERY = urllib.parse.urlencode({"recurso": RECURSO})


def api(nodo, ruta, cuerpo=None, metodo=None):
    datos = None if cuerpo is None else json.dumps(cuerpo).encode()
    req = urllib.request.Request(
        f"http://127.0.0.1:{8080+nodo}/api/token-ring/{ruta}",
        data=datos, headers={"Content-Type": "application/json"}, method=metodo
    )
    with urllib.request.urlopen(req, timeout=5) as respuesta:
        return json.load(respuesta)


def verificar(condicion, mensaje):
    if not condicion:
        raise RuntimeError(mensaje)


def encolar(nodo):
    op = api(nodo, "solicitudes", {"recurso": RECURSO, "duracionMs": DURACION_MS})
    verificar(op["estado"] == "EN_COLA_LOCAL", "Debe esperar a que se cree el token")
    print(f"N{nodo} EN COLA op={op['operacionId']}", flush=True)
    return nodo, op["operacionId"]


print(f"Recurso comun: {RECURSO}")
# Encolar las cuatro operaciones antes de crear el token, en paralelo.
with concurrent.futures.ThreadPoolExecutor(max_workers=len(NODOS)) as pool:
    solicitudes = dict(pool.map(encolar, NODOS))

inicio = api(PRIMERO, f"iniciar?{QUERY}", metodo="POST")
token_id = inicio["tokenId"]
verificar(token_id is not None, "No se creo el token")
print(f"TOKEN creado en N{PRIMERO}: {token_id}")

pendientes = dict(solicitudes)
terminadas = []
limite = time.monotonic() + 30
while pendientes and time.monotonic() < limite:
    for nodo, op_id in list(pendientes.items()):
        estado = api(nodo, f"solicitudes/{op_id}")
        verificar(estado["estado"] != "ERROR", f"Operacion fallida: {estado}")
        if estado["estado"] == "LIBERADO":
            terminadas.append(estado)
            del pendientes[nodo]
    if pendientes:
        time.sleep(0.1)
verificar(not pendientes, f"Operaciones aun pendientes: {pendientes}")

# Retirar el token al regresar al primer nodo, solo después de que todos
# los clientes hayan completado sus operaciones.
api(PRIMERO, f"detener?{QUERY}", metodo="POST")
limite = time.monotonic() + 15
while True:
    estado = api(PRIMERO, f"estado?{QUERY}")
    verificar(not estado["errorEnvio"], "Fallo en el transporte del token")
    if estado["detenido"]:
        break
    verificar(time.monotonic() < limite, "El token no regreso al nodo inicial")
    time.sleep(0.1)

ordenadas = sorted(terminadas, key=lambda op: op["inicioMs"])
verificar(tuple(op["nodo"] for op in ordenadas) == NODOS, "Orden de acceso incorrecto")
for op in ordenadas:
    verificar(op["inicioMs"] <= op["finMs"], "Intervalo invalido")
    print(f"N{op['nodo']} LIBERADO salto={op['salto']} "
          f"inicio={op['inicioMs']} fin={op['finMs']} "
          f"duracion={op['finMs']-op['inicioMs']} ms")
for anterior, siguiente in zip(ordenadas, ordenadas[1:]):
    verificar(anterior["finMs"] <= siguiente["inicioMs"],
              "Secciones criticas superpuestas")

eventos = []
for nodo in NODOS:
    eventos.extend(api(nodo, f"auditoria?{QUERY}"))
verificar({e["tokenId"] for e in eventos} == {token_id}, "Se encontro otro token")
creados = [e for e in eventos if e["tipo"] == "TOKEN_CREADO"]
retirados = [e for e in eventos if e["tipo"] == "TOKEN_DETENIDO"]
verificar(len(creados) == len(retirados) == 1, "Creacion o retiro duplicados")
enviados = sorted((e for e in eventos if e["tipo"] == "TOKEN_ENVIADO"), key=lambda e: e["salto"])
recibidos = sorted((e for e in eventos if e["tipo"] == "TOKEN_RECIBIDO"), key=lambda e: e["salto"])
verificar(len(enviados) == len(recibidos), "No coinciden los envios y recepciones")
verificar(len(enviados) >= len(NODOS), "Faltan saltos")
verificar(retirados[0]["salto"] == len(enviados), "Retiro en salto incorrecto")
for i, (envio, recepcion) in enumerate(zip(enviados, recibidos), 1):
    origen, destino = NODOS[(i-1) % len(NODOS)], NODOS[i % len(NODOS)]
    esperado = (i, origen, destino)
    verificar((envio["salto"], envio["origen"], envio["destino"]) == esperado,
              f"Envio inesperado: {envio}")
    verificar((recepcion["salto"], recepcion["origen"], recepcion["destino"]) == esperado,
              f"Recepcion inesperada: {recepcion}")
    print(f"TOKEN salto={i} N{origen} -> N{destino}")
for tipo in ("ENTRA", "SALE"):
    eventos_op = [e for e in eventos if e["tipo"] == tipo]
    verificar(len(eventos_op) == len(NODOS)
              and {e["operacionId"] for e in eventos_op} == set(solicitudes.values()),
              f"Faltan eventos {tipo}")
print("RESULTADO: 4/4 operaciones completadas; sin superposicion de secciones criticas.")
print(f"Mensajes del protocolo TOKEN={len(enviados)}; un solo token creado y retirado.")
print("Nota: el numero de saltos depende del movimiento del token cuando no hay pedidos.")
