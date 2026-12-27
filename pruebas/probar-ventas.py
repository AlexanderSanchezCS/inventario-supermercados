#!/usr/bin/env python3
"""Venta de la última unidad e idempotencia real en PostgreSQL."""
import concurrent.futures
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

MODOS = {
    "CENTRALIZADO": "centralizado",
    "RICART_AGRAWALA": "ricart-agrawala",
    "TOKEN_RING": "token-ring",
}
if len(sys.argv) != 2 or sys.argv[1] not in MODOS:
    sys.exit("Uso: python3 pruebas/probar-ventas.py CENTRALIZADO|RICART_AGRAWALA|TOKEN_RING")
MODO = sys.argv[1]
PREFIJO = MODOS[MODO]
INVENTARIO = 8085


def api(puerto, ruta, cuerpo=None, metodo=None):
    datos = None if cuerpo is None else json.dumps(cuerpo).encode()
    req = urllib.request.Request(
        f"http://127.0.0.1:{puerto}/{ruta}",
        data=datos, headers={"Content-Type": "application/json"}, method=metodo
    )
    with urllib.request.urlopen(req, timeout=5) as respuesta:
        return json.load(respuesta)


def verificar(condicion, mensaje):
    if not condicion:
        raise RuntimeError(mensaje)


def nodo_api(nodo, ruta, cuerpo=None, metodo=None):
    return api(8080+nodo, f"api/{PREFIJO}/{ruta}", cuerpo, metodo)


def espera_inventario():
    # La cola con consumidor confirma que el listener y el broker están listos.
    url = "http://127.0.0.1:15672/api/queues/%2F/inventario.ventas"
    import base64
    clave = base64.b64encode(b"inventario:inventario_dev").decode()
    req = urllib.request.Request(url, headers={"Authorization": f"Basic {clave}"})
    limite = time.monotonic() + 60
    while time.monotonic() < limite:
        try:
            with urllib.request.urlopen(req, timeout=2) as respuesta:
                if json.load(respuesta).get("consumers", 0) > 0:
                    return
        except (OSError, urllib.error.URLError):
            pass
        time.sleep(1)
    raise RuntimeError("ms-inventario no tiene consumidor RabbitMQ")


def stock_nuevo(cantidad):
    producto = "SKU-001"
    sucursal = "S1-" + uuid.uuid4().hex[:8]
    stock = api(INVENTARIO, "api/inventario/pruebas/stock",
                {"productoId": producto, "sucursalId": sucursal, "stock": cantidad})
    verificar(stock["stock"] == cantidad, "Stock inicial incorrecto")
    return producto, sucursal


def consultar_stock(producto, sucursal):
    return api(INVENTARIO, f"api/inventario/stock/{producto}/{sucursal}")


def ejecutar(producto, sucursal, ventas):
    recurso = f"{producto}:{sucursal}"
    query = urllib.parse.urlencode({"recurso": recurso})

    def enviar(v):
        nodo, venta_id, cantidad = v
        op = nodo_api(nodo, "ventas", {"recurso": recurso, "ventaId": venta_id, "cantidad": cantidad})
        print(f"N{nodo} solicita venta={venta_id} permiso={op['operacionId']}", flush=True)
        return nodo, op["operacionId"]

    with concurrent.futures.ThreadPoolExecutor(max_workers=len(ventas)) as pool:
        ops = list(pool.map(enviar, ventas))
    if MODO == "TOKEN_RING":
        nodo_api(1, f"iniciar?{query}", metodo="POST")

    pendientes = dict(ops)
    resultados = []
    limite = time.monotonic() + 40
    while pendientes and time.monotonic() < limite:
        for n, op_id in list(pendientes.items()):
            op = nodo_api(n, f"solicitudes/{op_id}")
            verificar(op["estado"] != "ERROR", f"Permiso retenido o venta de resultado incierto: {op}")
            if op["estado"] == "LIBERADO":
                resultado = op["resultado"]
                verificar(resultado is not None, "No hay respuesta de ms-inventario")
                resultados.append(op)
                del pendientes[n]
        if pendientes:
            time.sleep(0.1)
    verificar(not pendientes, f"Operaciones aun pendientes: {pendientes}")

    if MODO == "TOKEN_RING":
        nodo_api(1, f"detener?{query}", metodo="POST")
        limite = time.monotonic() + 15
        while True:
            estado = nodo_api(1, f"estado?{query}")
            verificar(not estado["errorEnvio"], "Fallo del token")
            if estado["detenido"]:
                break
            verificar(time.monotonic() < limite, "No regreso token")
            time.sleep(0.1)

    ordenadas = sorted(resultados, key=lambda x: x["inicioMs"])
    for previo, actual in zip(ordenadas, ordenadas[1:]):
        verificar(previo["finMs"] <= actual["inicioMs"], "Secciones criticas superpuestas")
    for op in ordenadas:
        r = op["resultado"]
        print(f"N{op['nodo']} {r['estado']} stockResultante={r['stockResultante']} "
              f"duplicada={r['duplicada']} venta={r['ventaId']}")
    return [op["resultado"] for op in ordenadas]


print(f"MODO: {MODO}")
espera_inventario()

print("\nPRUEBA 1: ultima unidad, dos ventas concurrentes")
p, s = stock_nuevo(1)
a, b = str(uuid.uuid4()), str(uuid.uuid4())
resultados = ejecutar(p, s, [(1, a, 1), (2, b, 1)])
verificar(sorted(r["estado"] for r in resultados) == ["CONFIRMADA", "SIN_STOCK"],
          "Se esperaba exactamente una venta exitosa y una rechazada")
verificar(not any(r["duplicada"] for r in resultados), "IDs distintos no son duplicados")
stock = consultar_stock(p, s)
verificar(stock["stock"] == 0 and stock["version"] == 1, f"Stock final inesperado: {stock}")
print(f"Stock final={stock['stock']} version={stock['version']} | OK: sin sobreventa")

print("\nPRUEBA 2: venta con el mismo ID desde dos nodos")
p, s = stock_nuevo(3)
venta = str(uuid.uuid4())
resultados = ejecutar(p, s, [(1, venta, 1), (2, venta, 1)])
verificar(all(r["estado"] == "CONFIRMADA" for r in resultados), "Resultado duplicado inconsistente")
verificar(sum(r["duplicada"] for r in resultados) == 1, "Debe detectarse exactamente una repeticion")
stock = consultar_stock(p, s)
verificar(stock["stock"] == 2 and stock["version"] == 1, f"Se descuento dos veces: {stock}")
print(f"Stock final={stock['stock']} version={stock['version']} | OK: un solo descuento")

print("\nRESULTADO: 2/2 escenarios de inventario real verificados en PostgreSQL.")
