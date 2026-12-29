#!/usr/bin/env python3
"""Prueba real de consenso bizantino OM(1) sobre los cuatro nodos (coordinador N4)."""
import json
import time
import urllib.request
import uuid

COORDINADOR = 4
TENIENTES = (1, 2, 3)
AJUSTE = -3
INVENTARIO = 8085


def pedir(url, metodo, cuerpo=None):
    datos = None if cuerpo is None else json.dumps(cuerpo).encode()
    req = urllib.request.Request(
        url, data=datos, method=metodo,
        headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=5) as respuesta:
        return json.load(respuesta)


def api(nodo, metodo, ruta, cuerpo=None):
    return pedir(f"http://127.0.0.1:{8080+nodo}/api/consenso/{ruta}", metodo, cuerpo)


def api_inventario(metodo, ruta, cuerpo=None):
    return pedir(f"http://127.0.0.1:{INVENTARIO}/{ruta}", metodo, cuerpo)


def traidor(nodo, activo):
    api(nodo, "PUT", f"traidor?activo={'true' if activo else 'false'}")


def ronda(titulo, nodo_traidor=None):
    for n in (*TENIENTES, COORDINADOR):
        traidor(n, n == nodo_traidor)
    producto = "SKU-001"
    sucursal = "S1-" + uuid.uuid4().hex[:6]
    recurso = f"{producto}:{sucursal}"
    preparado = api_inventario("POST", "api/inventario/pruebas/stock", {
        "productoId": producto, "sucursalId": sucursal, "stock": 10,
    })
    if preparado["stock"] != 10:
        raise RuntimeError(f"No se creó stock inicial de 10: {preparado}")

    op = api(COORDINADOR, "POST", "ajustes", {"recurso": recurso, "ajuste": AJUSTE})["operacionId"]
    limite = time.monotonic() + 10
    decisiones = {}
    while time.monotonic() < limite:
        decisiones = {n: api(n, "GET", f"ajustes/{op}") for n in TENIENTES}
        if all(v["decision"] is not None for v in decisiones.values()):
            break
        time.sleep(0.2)
    if any(v["decision"] is None for v in decisiones.values()):
        raise RuntimeError("No todos los tenientes decidieron dentro de 10 segundos")

    while time.monotonic() < limite:
        comandante = api(COORDINADOR, "GET", f"ajustes/{op}")
        aplicacion = comandante["aplicacion"]
        if aplicacion["estado"] != "PENDIENTE":
            break
        time.sleep(0.2)
    else:
        raise RuntimeError("La aplicación del ajuste siguió PENDIENTE después de 10 segundos")

    print(f"\n== {titulo}  (ajuste propuesto {AJUSTE})")
    for n, v in decisiones.items():
        marca = "  <- traidor" if n == nodo_traidor else ""
        print(f"  N{n} recibió {v['valoresRecibidos']} -> decide {v['decision']}{marca}")
    leales = [v["decision"] for n, v in decisiones.items() if n != nodo_traidor]
    if len(set(leales)) != 1 or None in leales:
        raise RuntimeError("Los tenientes leales no acordaron el mismo valor")
    if nodo_traidor != COORDINADOR and leales[0] != AJUSTE:
        raise RuntimeError("Con comandante leal se debía decidir su valor")
    if nodo_traidor == COORDINADOR and leales[0] != 0:
        raise RuntimeError("Con comandante traidor los tenientes leales debían decidir SIN_AJUSTE")

    stock_esperado = 10 if nodo_traidor == COORDINADOR else 7
    estado_aplicacion = "NO_APLICA" if nodo_traidor == COORDINADOR else "CONFIRMADA"
    if aplicacion["estado"] != estado_aplicacion:
        raise RuntimeError(f"Estado de aplicación inesperado: {aplicacion}")
    if stock_esperado == 7 and aplicacion["stockResultante"] != stock_esperado:
        raise RuntimeError(f"Resultado de stock inesperado en la ronda: {aplicacion}")
    if stock_esperado == 7 and aplicacion["operacionMutex"] is None:
        raise RuntimeError("La merma no registró su operación de exclusión mutua")

    stock_final = api_inventario("GET", f"api/inventario/stock/{producto}/{sucursal}")["stock"]
    if stock_final != stock_esperado:
        raise RuntimeError(f"Stock final {stock_final}; se esperaba {stock_esperado}")
    print(f"  Aplicación: {aplicacion['estado']} · stock {stock_final}")
    print(f"  OK: los nodos leales acordaron {leales[0]} y stock final={stock_final}")


try:
    ronda("Todos leales")
    ronda("Teniente N2 traidor", 2)
    ronda("Comandante N4 traidor", 4)
finally:
    for n in (*TENIENTES, COORDINADOR):
        traidor(n, False)
print("\nOM(1) correcto en los tres escenarios.")