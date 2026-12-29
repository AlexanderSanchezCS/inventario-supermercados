#!/usr/bin/env python3
"""Mensajes retrasados, heartbeats perdidos y coordinador aislado."""
from comun_eleccion import *

limpiar_fallos()
exigir_modo_centralizado()
lider, epoca, estados = acuerdo(NODOS)
limite = estados[1]["limiteMs"]
latido = estados[1]["heartbeatMs"]
otros = [n for n in NODOS if n != lider]
print(f"INICIAL ({estados[1]['algoritmo']}): coordinador=N{lider} epoca={epoca}", flush=True)
try:
    print("\nPRUEBA 1: heartbeats retrasados por debajo del limite", flush=True)
    retraso = (limite - latido) // 2
    inicio = ahora_ms()
    nodo(lider, "fallos", {"accion": "RETRASAR", "tipo": "HEARTBEAT", "retrasoMs": retraso})
    time.sleep(2 * limite / 1000)
    verificar(acuerdo(NODOS)[:2] == (lider, epoca), "El retraso cambio al coordinador")
    verificar(not mensajes_eleccion(NODOS, inicio), "El retraso provoco una eleccion")
    print(f"Retraso de {retraso} ms: sin elecciones, N{lider} sigue en la epoca {epoca}", flush=True)
    limpiar_fallos()
    time.sleep(limite / 1000)

    print("\nPRUEBA 2: se pierden los heartbeats del coordinador, pero sigue activo", flush=True)
    inicio = ahora_ms()
    nodo(lider, "fallos", {"accion": "DESCARTAR", "tipo": "HEARTBEAT"})
    esperar(lambda: mensajes_eleccion(NODOS, inicio).get("COORDINATOR"), 30, "no hubo eleccion")
    limpiar_fallos()
    actual = acuerdo(NODOS, max(NODOS))[:2]
    if estados[1]["algoritmo"] == "BULLY":
        # El coordinador responde OK a la elección y repite su anuncio.
        verificar(actual == (lider, epoca), f"Una sospecha falsa cambio la epoca: {actual}")
        print(f"Sospecha falsa: N{lider} repite su anuncio y conserva la epoca {epoca}", flush=True)
    else:
        # El anillo salta al nodo sospechoso y puede elegir a otro. Es seguro
        # porque cambia la época; el nodo mayor recupera el cargo al restaurarse.
        print(f"Sospecha falsa: el anillo salto a N{lider}; al restaurar, N{actual[0]} epoca={actual[1]}", flush=True)
        lider, epoca = actual

    print("\nPRUEBA 3: coordinador aislado, con el proceso activo", flush=True)
    producto, sucursal = crear_stock(1)
    recurso = f"{producto}:{sucursal}"
    nodo(lider, "fallos/aislar", metodo="POST")
    nuevo, nueva_epoca, _ = acuerdo(otros, max(otros), epoca + 1)
    aislado = nodo(lider, "eleccion")
    verificar(aislado["coordinador"] == lider and aislado["epoca"] == epoca,
              f"El nodo aislado no deberia conocer el cambio: {aislado}")
    print(f"N{nuevo} coordina con epoca={nueva_epoca}; N{lider} aislado aun se cree coordinador", flush=True)
    op = vender(lider, recurso)
    op = esperar_operacion(lider, op["operacionId"])
    verificar(op["resultado"]["estado"] == "PERMISO_INVALIDO", f"El nodo aislado pudo vender: {op}")
    verificar(stock(producto, sucursal)["stock"] == 1, "El nodo aislado modifico el stock")
    print(f"Venta con el permiso de N{lider} (epoca {epoca}) RECHAZADA; stock=1", flush=True)
    op = vender(otros[0], recurso)
    op = esperar_operacion(otros[0], op["operacionId"])
    verificar(op["resultado"]["estado"] == "CONFIRMADA", f"Venta con N{nuevo} fallida: {op}")
    print(f"Venta con el permiso de N{nuevo} CONFIRMADA; stock=0", flush=True)
    limpiar_fallos()
    vuelto, epoca_final, _ = acuerdo(NODOS, max(NODOS), nueva_epoca + 1)
    print(f"Enlace restaurado: coordinador=N{vuelto} epoca={epoca_final}", flush=True)
finally:
    limpiar_fallos()
print("\nRESULTADO: 3/3 ESCENARIOS DE FALLOS VERIFICADOS.")
