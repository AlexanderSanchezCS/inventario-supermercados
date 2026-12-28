#!/usr/bin/env python3
"""Prueba real de consenso bizantino OM(1) sobre los cuatro nodos (coordinador N4)."""
import json
import time
import urllib.request
import uuid

COORDINADOR = 4
TENIENTES = (1, 2, 3)
AJUSTE = -3


def api(nodo, metodo, ruta, cuerpo=None):
    datos = None if cuerpo is None else json.dumps(cuerpo).encode()
    req = urllib.request.Request(
        f"http://127.0.0.1:{8080+nodo}/api/consenso/{ruta}", data=datos, method=metodo,
        headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=5) as respuesta:
        return json.load(respuesta)


def traidor(nodo, activo):
    api(nodo, "PUT", f"traidor?activo={'true' if activo else 'false'}")


def ronda(titulo, nodo_traidor=None):
    for n in (*TENIENTES, COORDINADOR):
        traidor(n, n == nodo_traidor)
    recurso = "SKU-001:S1-" + uuid.uuid4().hex[:6]
    op = api(COORDINADOR, "POST", "ajustes", {"recurso": recurso, "ajuste": AJUSTE})["operacionId"]
    time.sleep(1.5)
    print(f"\n== {titulo}  (ajuste propuesto {AJUSTE})")
    decisiones = {}
    for n in TENIENTES:
        v = api(n, "GET", f"ajustes/{op}")
        decisiones[n] = v["decision"]
        marca = "  <- traidor" if n == nodo_traidor else ""
        print(f"  N{n} recibió {v['valoresRecibidos']} -> decide {v['decision']}{marca}")
    leales = [d for n, d in decisiones.items() if n != nodo_traidor]
    if len(set(leales)) != 1 or None in leales:
        raise RuntimeError("Los tenientes leales no acordaron el mismo valor")
    if nodo_traidor != COORDINADOR and leales[0] != AJUSTE:
        raise RuntimeError("Con comandante leal se debía decidir su valor")
    print("  OK: los nodos leales acordaron", leales[0])


ronda("Todos leales")
ronda("Teniente N2 traidor", 2)
ronda("Comandante N4 traidor", 4)
for n in (*TENIENTES, COORDINADOR):
    traidor(n, False)
print("\nOM(1) correcto en los tres escenarios.")