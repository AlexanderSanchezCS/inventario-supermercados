#!/usr/bin/env python3
"""Ventas persistidas por ms-ventas: idempotencia, concurrencia e historial."""
import concurrent.futures
import json
import time
import urllib.request
import uuid

VENTAS = 8087
INVENTARIO = 8085


def api(puerto, ruta, cuerpo=None, metodo=None, timeout=15):
    datos = None if cuerpo is None else json.dumps(cuerpo).encode()
    solicitud = urllib.request.Request(
        f"http://127.0.0.1:{puerto}/{ruta}",
        data=datos,
        headers={"Content-Type": "application/json"},
        method=metodo,
    )
    with urllib.request.urlopen(solicitud, timeout=timeout) as respuesta:
        return json.load(respuesta)


def verificar(condicion, mensaje):
    if not condicion:
        raise RuntimeError(mensaje)


def preparar_stock(cantidad):
    producto = "SKU-001"
    sucursal = "S1-VTAS-" + uuid.uuid4().hex[:8]
    stock = api(INVENTARIO, "api/inventario/pruebas/stock", {
        "productoId": producto,
        "sucursalId": sucursal,
        "stock": cantidad,
    })
    verificar(stock["stock"] == cantidad, f"Stock inicial incorrecto: {stock}")
    return producto, sucursal


def esperar_servicio():
    limite = time.monotonic() + 60
    while time.monotonic() < limite:
        try:
            api(VENTAS, "api/ventas?limite=1", timeout=2)
            return
        except OSError:
            time.sleep(1)
    raise RuntimeError("ms-ventas no respondio en 60 segundos")


def vender(producto, sucursal, venta_id, nodo=None):
    cuerpo = {
        "productoId": producto,
        "sucursalId": sucursal,
        "cantidad": 1,
        "ventaId": venta_id,
    }
    if nodo is not None:
        cuerpo["nodo"] = nodo
    return api(VENTAS, "api/ventas", cuerpo, timeout=15)


print("Esperando ms-ventas...")
esperar_servicio()

print("\nPRUEBA 1: venta normal y reintento idempotente")
producto, sucursal = preparar_stock(3)
venta_id = str(uuid.uuid4())
normal = vender(producto, sucursal, venta_id)
verificar(normal["estado"] == "CONFIRMADA", f"Venta normal inesperada: {normal}")
repetida = vender(producto, sucursal, venta_id, nodo=2)
verificar(repetida["ventaId"] == venta_id and repetida["estado"] == "CONFIRMADA",
          f"Reintento no devolvio la venta registrada: {repetida}")
verificar(repetida["nodoOrigen"] == normal["nodoOrigen"], "El reintento cambio el nodo original")
print(f"{normal['estado']} | ventaId={venta_id} | nodo=N{normal['nodoOrigen']} | reintento idempotente OK")

print("\nPRUEBA 2: dos solicitudes simultaneas para stock 1")
producto, sucursal = preparar_stock(1)
ids = [str(uuid.uuid4()), str(uuid.uuid4())]
with concurrent.futures.ThreadPoolExecutor(max_workers=2) as grupo:
    futuros = [
        grupo.submit(vender, producto, sucursal, ids[0], 1),
        grupo.submit(vender, producto, sucursal, ids[1], 2),
    ]
    resultados = [futuro.result() for futuro in futuros]

estados = sorted(venta["estado"] for venta in resultados)
verificar(estados == ["CONFIRMADA", "SIN_STOCK"], f"Resultados concurrentes inesperados: {resultados}")
print(" | ".join(f"N{venta['nodoOrigen']} {venta['estado']}" for venta in resultados))

print("\nPRUEBA 3: historial persistido")
historial = api(VENTAS, "api/ventas?limite=50")
registradas = {venta["ventaId"] for venta in historial}
verificar(set(ids).issubset(registradas), "El historial no contiene las dos ventas concurrentes")
for venta_id in ids:
    detalle = api(VENTAS, f"api/ventas/{venta_id}")
    verificar(detalle["ventaId"] == venta_id, f"Consulta individual incorrecta: {detalle}")
print(f"GET /api/ventas devolvio las dos ventas concurrentes; {len(historial)} registros en la pagina.")

print("\nRESULTADO: venta normal, idempotencia, concurrencia e historial verificados.")
