"""Funciones compartidas por las pruebas de elección y de fallos."""
import json
import subprocess
import time
import urllib.error
import urllib.request
import uuid

NODOS = (1, 2, 3, 4)
INVENTARIO = 8085


def api(puerto, ruta, cuerpo=None, metodo=None):
    datos = None if cuerpo is None else json.dumps(cuerpo).encode()
    req = urllib.request.Request(f"http://127.0.0.1:{puerto}/{ruta}", data=datos,
                                 headers={"Content-Type": "application/json"}, method=metodo)
    with urllib.request.urlopen(req, timeout=5) as respuesta:
        texto = respuesta.read()
        return json.loads(texto) if texto else None


def nodo(n, ruta, cuerpo=None, metodo=None):
    return api(8080 + n, f"api/{ruta}", cuerpo, metodo)


def verificar(condicion, mensaje):
    if not condicion:
        raise RuntimeError(mensaje)


def ahora_ms():
    return int(time.time() * 1000)


def esperar(funcion, segundos, mensaje, pausa=0.1):
    """Repite la consulta hasta obtener un valor verdadero."""
    limite = time.monotonic() + segundos
    while time.monotonic() < limite:
        try:
            valor = funcion()
            if valor:
                return valor
        except OSError:
            pass  # El nodo está reiniciándose.
        time.sleep(pausa)
    raise RuntimeError(f"Tiempo agotado: {mensaje}")


def control():
    return api(INVENTARIO, "api/inventario/control")


def acuerdo(vivos, coordinador=None, epoca_minima=0, segundos=60):
    """Espera a que todos los nodos vivos y ms-inventario coincidan."""
    def consultar():
        estados = {n: nodo(n, "eleccion") for n in vivos}
        pares = {(e["coordinador"], e["epoca"]) for e in estados.values()}
        if len(pares) != 1 or any(e["fase"] != "INACTIVO" or e["cambiandoEpoca"] for e in estados.values()):
            return None
        lider, epoca = pares.pop()
        if lider is None or epoca < epoca_minima or (coordinador and lider != coordinador):
            return None
        c = control()
        if c["algoritmo"] == "CENTRALIZADO" and (c["coordinadorId"], c["epoca"]) != (lider, epoca):
            return None
        return estados
    estados = esperar(consultar, segundos, f"sin acuerdo entre N{vivos}")
    uno = next(iter(estados.values()))
    return uno["coordinador"], uno["epoca"], estados


def compose(*args):
    subprocess.run(["docker", "compose", *args], check=True,
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def mensajes_eleccion(vivos, desde):
    """Cuenta los envíos de elección registrados por los nodos vivos."""
    cuenta = {}
    for n in vivos:
        for m in nodo(n, f"mensajes?algoritmo=ELECCION&desdeMs={desde}"):
            if m["evento"] == "ENVIO":
                cuenta[m["tipo"]] = cuenta.get(m["tipo"], 0) + 1
    return cuenta


def crear_stock(cantidad):
    producto, sucursal = "SKU-001", "S1-eleccion-" + uuid.uuid4().hex[:8]
    api(INVENTARIO, "api/inventario/pruebas/stock",
        {"productoId": producto, "sucursalId": sucursal, "stock": cantidad})
    return producto, sucursal


def stock(producto, sucursal):
    return api(INVENTARIO, f"api/inventario/stock/{producto}/{sucursal}")


def vender(n, recurso, pausar=False, venta=None):
    return nodo(n, "centralizado/ventas", {"recurso": recurso, "ventaId": venta or str(uuid.uuid4()),
                                           "cantidad": 1, "pausarAntesDeInventario": pausar})


def esperar_operacion(n, op_id, objetivo="LIBERADO", segundos=30):
    def consultar():
        op = nodo(n, f"centralizado/solicitudes/{op_id}")
        verificar(op["estado"] != "ERROR", f"Operacion fallida: {op}")
        return op if op["estado"] == objetivo else None
    return esperar(consultar, segundos, f"operacion {op_id} no llego a {objetivo}")


def limpiar_fallos():
    for n in NODOS:
        try:
            nodo(n, "fallos", metodo="DELETE")
        except OSError:
            pass


def exigir_modo_centralizado():
    try:
        nodo(1, "centralizado/solicitudes/" + str(uuid.uuid4()))
    except urllib.error.HTTPError as e:
        if "Operacion desconocida" in e.read().decode(errors="replace"):
            return
    # Spring Boot oculta el mensaje del 404: se confirma con la autoridad.
    verificar(control()["algoritmo"] == "CENTRALIZADO", "Esta prueba requiere MUTEX_ALGORITHM=CENTRALIZADO")
