#!/usr/bin/env python3
"""Prueba de Outbox, réplica desconectada, reentrega y persistencia local.

Ejecutar desde la raíz del repositorio con los cuatro nodos y el inventario
activos en modo CENTRALIZADO. Detiene y restaura un nodo no coordinador.
No elimina volúmenes ni modifica la época vigente.
"""
import base64
import json
import subprocess
import time
import urllib.error
import urllib.request
import uuid

NODOS = (1, 2, 3, 4)


def api(puerto, ruta, cuerpo=None, metodo=None, headers=None):
    data = None if cuerpo is None else json.dumps(cuerpo).encode()
    req = urllib.request.Request(f"http://127.0.0.1:{puerto}/{ruta}",
                                 data=data, method=metodo,
                                 headers={"Content-Type": "application/json", **(headers or {})})
    with urllib.request.urlopen(req, timeout=5) as res:
        contenido = res.read()
        return json.loads(contenido) if contenido else None


def verificar(condicion, mensaje):
    if not condicion:
        raise RuntimeError(mensaje)


def esperar(descripcion, consulta, condicion, segundos=90):
    limite = time.monotonic() + segundos
    ultimo = None
    while time.monotonic() < limite:
        try:
            ultimo = consulta()
            if condicion(ultimo):
                return ultimo
        except urllib.error.HTTPError as e:
            if e.code not in (404, 502, 503, 504):
                raise
            ultimo = str(e)
        except (OSError, TimeoutError) as e:
            ultimo = str(e)
        time.sleep(0.3)
    raise RuntimeError(f"Timeout: {descripcion}; ultimo resultado={ultimo}")


def venta(nodo, producto, sucursal, cantidad, venta_id=None):
    solicitud = api(8080+nodo, "api/centralizado/ventas",
                    {"recurso": f"{producto}:{sucursal}",
                     "ventaId": venta_id or str(uuid.uuid4()),
                     "cantidad": cantidad})
    op_id = solicitud["operacionId"]

    def termino(op):
        verificar(op["estado"] != "ERROR", f"Operacion fallida: {op}")
        return op["estado"] == "LIBERADO"

    return esperar(f"venta {op_id}",
                   lambda: api(8080+nodo, f"api/centralizado/solicitudes/{op_id}"),
                   termino)["resultado"]


def esperar_stock(nodo, producto, sucursal, stock, version):
    replica = esperar(f"replica N{nodo} stock={stock} version={version}",
                      lambda: api(8080+nodo, f"api/replica/stock/{producto}/{sucursal}"),
                      lambda r: r["stock"] == stock and r["version"] == version)
    print(f"N{nodo} replica: stock={replica['stock']} version={replica['version']}", flush=True)
    return replica


def evento_publicado(producto, sucursal, version, intentos=1):
    def consulta():
        eventos = api(8085, f"api/inventario/outbox/{producto}/{sucursal}")
        return next((e for e in eventos if e["version"] == version), None)

    return esperar(f"outbox version={version}",
                   consulta, lambda e: e is not None and e["publicado"]
                   and e["intentos"] >= intentos)


def cola(nodo):
    credenciales = base64.b64encode(b"inventario:inventario_dev").decode()
    return api(15672, f"api/queues/%2F/inventario.replica.{nodo}",
               headers={"Authorization": f"Basic {credenciales}"})


def compose(*args):
    subprocess.run(["docker", "compose", *args], check=True)


def main():
    control = esperar("control de escrituras", lambda: api(8085, "api/inventario/control"),
                     lambda c: c is not None)
    verificar(control["habilitada"] and control["algoritmo"] == "CENTRALIZADO",
              "El ensayo requiere modo CENTRALIZADO y escrituras habilitadas")
    lider = control["coordinadorId"]
    desconectado = max(n for n in NODOS if n != lider)
    cliente = min(n for n in NODOS if n not in (lider, desconectado))
    producto, sucursal = "SKU-001", "S1-outbox-"+uuid.uuid4().hex[:8]

    print(f"Recurso: {producto}:{sucursal}; coordinador=N{lider}; epoca={control['epoca']}", flush=True)
    print("\nPRUEBA 1: Inicializacion y difusion a las cuatro replicas", flush=True)
    api(8085, "api/inventario/pruebas/stock",
        {"productoId": producto, "sucursalId": sucursal, "stock": 3})
    inicial = evento_publicado(producto, sucursal, 0)
    for nodo in NODOS:
        esperar_stock(nodo, producto, sucursal, 3, 0)
    print(f"OUTBOX inicial PUBLICADO evento={inicial['eventoId']}", flush=True)

    print(f"\nPRUEBA 2: Venta con N{desconectado} desconectado", flush=True)
    detenido = False
    try:
        compose("stop", "-t", "1", f"nodo{desconectado}")
        detenido = True
        # El broker debe haber detectado la desconexión del consumidor.
        esperar("consumidor desconectado", lambda: cola(desconectado),
                lambda q: q.get("consumers") == 0)
        venta_id = str(uuid.uuid4())
        r = venta(cliente, producto, sucursal, 1, venta_id)
        verificar(r["estado"] == "CONFIRMADA" and r["stockResultante"] == 2, f"Venta inesperada: {r}")
        print(f"Venta CONFIRMADA id={venta_id}; stock=2", flush=True)
        actualizado = evento_publicado(producto, sucursal, 1)
        verificar(actualizado["ventaId"] == venta_id and actualizado["tipo"] == "INVENTORY_UPDATED",
                  f"Evento no corresponde a la venta: {actualizado}")
        print(f"OUTBOX PUBLICADO evento={actualizado['eventoId']}", flush=True)
        for nodo in NODOS:
            if nodo != desconectado:
                esperar_stock(nodo, producto, sucursal, 2, 1)
        pendiente = esperar("mensaje durable pendiente", lambda: cola(desconectado),
                            lambda q: q.get("messages_ready", 0) >= 1 and q.get("consumers") == 0)
        print(f"Cola durable inventario.replica.{desconectado}: "
              f"mensajes listos={pendiente['messages_ready']}, consumidores=0", flush=True)
        verificar(pendiente["durable"], "La cola no es durable")
        compose("start", f"nodo{desconectado}")
        detenido = False
        esperar_stock(desconectado, producto, sucursal, 2, 1)
        print("Replica recuperada y actualizada sin repetir la venta.", flush=True)
    finally:
        if detenido:
            compose("start", f"nodo{desconectado}")

    print("\nPRUEBA 3: Republicacion del mismo evento, sin aplicar otro descuento", flush=True)
    id_evento = actualizado["eventoId"]
    api(8085, f"api/inventario/pruebas/outbox/{id_evento}/republicar", metodo="POST")
    repetido = evento_publicado(producto, sucursal, 1, actualizado["intentos"]+1)
    verificar(repetido["eventoId"] == id_evento, "La identidad del evento cambio")
    for nodo in NODOS:
        recibido = esperar(f"reentrega en N{nodo}",
                           lambda: api(8080+nodo, f"api/replica/eventos/{id_evento}"),
                           lambda e: e["reentregas"] >= 1)
        print(f"N{nodo} DUPLICADO IGNORADO: reentregas={recibido['reentregas']}", flush=True)
        esperar_stock(nodo, producto, sucursal, 2, 1)

    print("\nPRUEBA 4: Reentrega de una version antigua", flush=True)
    api(8085, f"api/inventario/pruebas/outbox/{inicial['eventoId']}/republicar", metodo="POST")
    evento_publicado(producto, sucursal, 0, inicial["intentos"]+1)
    for nodo in NODOS:
        esperar(f"evento antiguo recibido N{nodo}",
                lambda: api(8080+nodo, f"api/replica/eventos/{inicial['eventoId']}"),
                lambda e: e["reentregas"] >= 1)
        esperar_stock(nodo, producto, sucursal, 2, 1)

    print("\nPRUEBA 5: Venta repetida y venta rechazada no crean eventos adicionales", flush=True)
    duplicada = venta(cliente, producto, sucursal, 1, venta_id)
    verificar(duplicada["estado"] == "CONFIRMADA" and duplicada["duplicada"],
              f"Venta repetida no deduplicada: {duplicada}")
    rechazo = venta(cliente, producto, sucursal, 5)
    verificar(rechazo["estado"] == "SIN_STOCK", f"Venta sin stock inesperada: {rechazo}")
    eventos = api(8085, f"api/inventario/outbox/{producto}/{sucursal}")
    verificar(len(eventos) == 2, f"Outbox contiene eventos extra: {eventos}")
    principal = api(8085, f"api/inventario/stock/{producto}/{sucursal}")
    verificar(principal["stock"] == 2 and principal["version"] == 1,
              f"Stock principal inesperado: {principal}")
    print("PostgreSQL: stock=2 version=1; outbox=2 eventos (inicializacion y venta)", flush=True)

    print(f"\nPRUEBA 6: Persistencia local tras reiniciar N{desconectado}", flush=True)
    compose("restart", f"nodo{desconectado}")
    esperar_stock(desconectado, producto, sucursal, 2, 1)
    evento = esperar("registro de deduplicacion persistente",
                     lambda: api(8080+desconectado, f"api/replica/eventos/{id_evento}"),
                     lambda e: e["reentregas"] >= 1)
    print(f"N{desconectado} conserva su replica y registro de evento {evento['eventoId']}", flush=True)
    print("\nRESULTADO: 6/6 escenarios de Outbox y replicacion verificados.", flush=True)


if __name__ == "__main__":
    main()
