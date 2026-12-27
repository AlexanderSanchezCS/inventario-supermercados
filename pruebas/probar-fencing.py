#!/usr/bin/env python3
"""Prueba controlada de permiso anterior tras caída del coordinador fijo."""
import json
import pathlib
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

CONTEXTO = pathlib.Path.home()/".cache"/"inventario-supermercados"/"fencing.json"


def api(puerto, ruta, cuerpo=None, metodo=None):
    datos = None if cuerpo is None else json.dumps(cuerpo).encode()
    req = urllib.request.Request(f"http://127.0.0.1:{puerto}/{ruta}", data=datos,
                                 headers={"Content-Type": "application/json"}, method=metodo)
    with urllib.request.urlopen(req, timeout=5) as respuesta:
        return json.load(respuesta)


def verificar(condicion, mensaje):
    if not condicion:
        raise RuntimeError(mensaje)


def control():
    limite = time.monotonic()+60
    while time.monotonic() < limite:
        try:
            return api(8085, "api/inventario/control")
        except OSError:
            time.sleep(1)
    raise RuntimeError("ms-inventario no responde")


def esperar(nodo, op_id, objetivo):
    limite = time.monotonic()+30
    while time.monotonic() < limite:
        op = api(8080+nodo, f"api/centralizado/solicitudes/{op_id}")
        if op["estado"] == objetivo:
            return op
        verificar(op["estado"] != "ERROR", f"Operacion fallida: {op}")
        time.sleep(0.1)
    raise RuntimeError(f"No se alcanzo {objetivo} en {op_id}")


def solicitar(nodo, recurso, pausa=False):
    return api(8080+nodo, "api/centralizado/ventas",
               {"recurso": recurso, "ventaId": str(uuid.uuid4()), "cantidad": 1,
                "pausarAntesDeInventario": pausa})


def consultar_stock(producto, sucursal):
    return api(8085, f"api/inventario/stock/{producto}/{sucursal}")


def preparar():
    actual = control()
    verificar(actual["habilitada"] and actual["algoritmo"] == "CENTRALIZADO",
              "El control debe estar activo en modo CENTRALIZADO")
    anterior = actual["coordinadorId"]
    epoca = actual["epoca"]
    nuevo = max(n for n in (1,2,3,4) if n != anterior)
    cliente = min(n for n in (1,2,3,4) if n not in (anterior, nuevo))
    producto, sucursal = "SKU-001", "S1-fencing-"+uuid.uuid4().hex[:8]
    recurso = f"{producto}:{sucursal}"
    api(8085, "api/inventario/pruebas/stock",
        {"productoId": producto, "sucursalId": sucursal, "stock": 2})
    print(f"Control INICIAL: epoca={epoca}, coordinador=N{anterior}, stock=2", flush=True)

    op = solicitar(cliente, recurso)
    normal = esperar(cliente, op["operacionId"], "LIBERADO")
    verificar(normal["resultado"]["estado"] == "CONFIRMADA", "La configuracion de nodos no coincide con el control")
    verificar(consultar_stock(producto, sucursal)["stock"] == 1, "Descuento inicial incorrecto")
    print("Venta normal confirmada; stock=1", flush=True)

    op = solicitar(cliente, recurso, pausa=True)
    viejo = esperar(cliente, op["operacionId"], "PAUSADA_CON_PERMISO")
    verificar(viejo["epoca"] == epoca, "Permiso de epoca inesperada")
    query = urllib.parse.urlencode({"recurso": recurso})
    auditoria = api(8080+anterior, f"api/centralizado/auditoria?{query}")
    verificar(any(e["tipo"] == "GRANT" and e["operacionId"] == viejo["operacionId"]
                  for e in auditoria), "No se encontro el GRANT del permiso antiguo")
    print(f"N{cliente} posee permiso de N{anterior} epoca={epoca}, venta pausada", flush=True)

    suspendido = api(8085, "api/inventario/control/suspender", {"epocaEsperada": epoca})
    verificar(not suspendido["habilitada"], "No se suspendieron escrituras")
    print(f"Escrituras suspendidas. Deteniendo nodo{anterior} de forma controlada...", flush=True)
    subprocess.run(["docker", "compose", "stop", "-t", "1", f"nodo{anterior}"], check=True)

    vigente = api(8085, "api/inventario/control/activar",
                  {"epocaEsperada": epoca, "coordinadorId": nuevo, "algoritmo": "CENTRALIZADO"})
    verificar(vigente["epoca"] == epoca+1 and vigente["coordinadorId"] == nuevo
              and vigente["habilitada"], "Transicion incorrecta")
    print(f"Control NUEVO: epoca={vigente['epoca']}, coordinador=N{nuevo}", flush=True)

    # Reiniciar la sección del permiso anterior, que fue concedido antes de detener N4.
    api(8080+cliente, f"api/centralizado/pruebas/reanudar/{viejo['operacionId']}", metodo="POST")
    rechazo = esperar(cliente, viejo["operacionId"], "LIBERADO")
    verificar(rechazo["resultado"]["estado"] == "PERMISO_INVALIDO", "El permiso anterior no fue rechazado")
    stock = consultar_stock(producto, sucursal)
    verificar(stock["stock"] == 1 and stock["version"] == 1, "Un permiso anterior modifico stock")
    print(f"Permiso de epoca {epoca} RECHAZADO; stock=1 version=1", flush=True)

    # El compare-and-set de la época evita una segunda activación con el valor anterior.
    try:
        api(8085, "api/inventario/control/activar",
            {"epocaEsperada": epoca, "coordinadorId": anterior, "algoritmo": "CENTRALIZADO"})
    except urllib.error.HTTPError as e:
        verificar(e.code == 409, "Se esperaba conflicto por epoca antigua")
    else:
        raise RuntimeError("Se acepto una transicion obsoleta")
    print("Activacion repetida con epoca anterior rechazada (HTTP 409)", flush=True)

    CONTEXTO.parent.mkdir(parents=True, exist_ok=True)
    CONTEXTO.write_text(json.dumps({"producto": producto, "sucursal": sucursal, "cliente": cliente,
        "control": vigente}, indent=2), encoding="utf-8")
    print("\nPreparacion correcta. Ejecutar para configurar todos los nodos:")
    print(f"COORDINATOR_ID={nuevo} CLUSTER_EPOCH={vigente['epoca']} MUTEX_ALGORITHM=CENTRALIZADO docker compose up -d")
    print("bash pruebas/probar-rabbitmq.sh")
    print("python3 pruebas/probar-fencing.py validar")


def validar():
    contexto = json.loads(CONTEXTO.read_text(encoding="utf-8"))
    verificar(control() == contexto["control"], "No se conservo el control persistente")
    p, s = contexto["producto"], contexto["sucursal"]
    cliente = contexto["cliente"]
    verificar(consultar_stock(p, s)["stock"] == 1, "Estado previo de prueba incorrecto")
    op = solicitar(cliente, f"{p}:{s}")
    nuevo = esperar(cliente, op["operacionId"], "LIBERADO")
    verificar(nuevo["epoca"] == contexto["control"]["epoca"]
              and nuevo["resultado"]["estado"] == "CONFIRMADA",
              "La venta con permiso actual no fue confirmada")
    stock = consultar_stock(p,s)
    verificar(stock["stock"] == 0 and stock["version"] == 2, f"Stock final inesperado: {stock}")
    print(f"Control duradero conservado: {contexto['control']}")
    print("Venta con permiso y época nuevos CONFIRMADA; stock=0 version=2")
    print("RESULTADO: FENCING VERIFICADO. El permiso antiguo se rechazo y el nuevo fue aceptado.")


if len(sys.argv) != 2 or sys.argv[1] not in ("preparar", "validar"):
    sys.exit("Uso: python3 pruebas/probar-fencing.py preparar|validar")
if sys.argv[1] == "preparar":
    preparar()
else:
    validar()
