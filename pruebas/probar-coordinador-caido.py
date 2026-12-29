#!/usr/bin/env python3
"""Coordinador caído con un permiso activo.

Un nodo recibe GRANT y queda en pausa antes de descontar. El coordinador cae,
Bully o Anillo elige otro con una época nueva y la venta anterior se reanuda.
Repite con elección automática el escenario manual de probar-fencing.py.
"""
from comun_eleccion import *

limpiar_fallos()
exigir_modo_centralizado()
lider, epoca, estados = acuerdo(NODOS)
vivos = [n for n in NODOS if n != lider]
titular, en_cola = vivos[0], vivos[1]
print(f"INICIAL ({estados[1]['algoritmo']}): coordinador=N{lider} epoca={epoca}", flush=True)

producto, sucursal = crear_stock(2)
recurso = f"{producto}:{sucursal}"
viejo = vender(titular, recurso, pausar=True)
viejo = esperar_operacion(titular, viejo["operacionId"], "PAUSADA_CON_PERMISO")
espera = vender(en_cola, recurso)
print(f"N{titular} tiene el permiso de la epoca {epoca} y esta en pausa; N{en_cola} espera en la cola", flush=True)

compose("kill", f"nodo{lider}")
try:
    nuevo, nueva_epoca, _ = acuerdo(vivos, max(vivos), epoca + 1)
    print(f"N{lider} detenido -> N{nuevo} elegido con epoca={nueva_epoca}", flush=True)

    espera = esperar_operacion(en_cola, espera["operacionId"])
    verificar(espera["epoca"] == nueva_epoca and espera["resultado"]["estado"] == "CONFIRMADA",
              f"La solicitud pendiente no se atendio con la epoca nueva: {espera}")
    antes = stock(producto, sucursal)
    verificar(antes["stock"] == 1, f"Stock inesperado: {antes}")
    print(f"Solicitud pendiente de N{en_cola} atendida por N{nuevo}: CONFIRMADA, stock=1", flush=True)

    nodo(titular, f"centralizado/pruebas/reanudar/{viejo['operacionId']}", metodo="POST")
    rechazo = esperar_operacion(titular, viejo["operacionId"])
    verificar(rechazo["resultado"]["estado"] == "PERMISO_INVALIDO", f"El permiso anterior se acepto: {rechazo}")
    verificar(stock(producto, sucursal) == antes, "El permiso anterior modifico el stock")
    print(f"Permiso de la epoca {epoca} RECHAZADO; el stock sigue en 1", flush=True)

    op = vender(titular, recurso, venta=None)
    op = esperar_operacion(titular, op["operacionId"])
    final = stock(producto, sucursal)
    verificar(op["resultado"]["estado"] == "CONFIRMADA" and final["stock"] == 0, f"Venta nueva fallida: {op}")
    print(f"Venta con la epoca {nueva_epoca} CONFIRMADA; stock final=0 version={final['version']}", flush=True)
finally:
    compose("start", f"nodo{lider}")
vuelto, epoca_final, _ = acuerdo(NODOS, max(NODOS), nueva_epoca, segundos=90)
print(f"Nodo{lider} reiniciado: coordinador=N{vuelto} epoca={epoca_final}")
print("\nRESULTADO: COORDINADOR CAIDO CON PERMISO VERIFICADO.")
