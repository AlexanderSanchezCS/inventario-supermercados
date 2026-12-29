#!/usr/bin/env python3
"""Caída del líder: detección por heartbeat, elección y recuperación.

Detiene de forma abrupta el contenedor del coordinador, mide el tiempo hasta
que todos los nodos vivos reconocen al nuevo y vuelve a iniciarlo.
"""
import argparse
import statistics

from comun_eleccion import *

p = argparse.ArgumentParser()
p.add_argument("--repeticiones", type=int, default=1)
args = p.parse_args()


def una_vez(numero):
    lider, epoca, estados = acuerdo(NODOS)
    algoritmo = estados[1]["algoritmo"]
    centralizado = control()["algoritmo"] == "CENTRALIZADO"
    print(f"\nPRUEBA {numero} ({algoritmo}): coordinador=N{lider} epoca={epoca}", flush=True)
    vivos = [n for n in NODOS if n != lider]

    inicio = ahora_ms()
    compose("kill", f"nodo{lider}")
    try:
        esperado = max(vivos)
        nuevo, nueva_epoca, estados = acuerdo(vivos, esperado)
        verificar(nueva_epoca == epoca + 1 if centralizado else nueva_epoca == epoca,
                  f"Epoca inesperada: {epoca} -> {nueva_epoca}")
        registros = [e["historial"][0] for e in estados.values()]
        detectado = min(r["detectadoMs"] for r in registros if r["detectadoMs"])
        acordado = max(r["acordadoMs"] for r in registros)
        deteccion, convergencia = detectado - inicio, acordado - detectado
        cuenta = mensajes_eleccion(vivos, inicio)
        print(f"N{lider} detenido -> N{nuevo} epoca={nueva_epoca}, reconocido por {len(vivos)}/{len(vivos)} nodos vivos")
        print(f"Deteccion={deteccion} ms | convergencia={convergencia} ms | total={deteccion + convergencia} ms")
        print("Mensajes: " + ", ".join(f"{k}={v}" for k, v in sorted(cuenta.items()))
              + f" (total {sum(cuenta.values())}, sin heartbeats)", flush=True)
        if centralizado:
            producto, sucursal = crear_stock(1)
            op = vender(min(vivos), f"{producto}:{sucursal}")
            op = esperar_operacion(min(vivos), op["operacionId"])
            verificar(op["resultado"]["estado"] == "CONFIRMADA" and op["epoca"] == nueva_epoca,
                      f"Venta con el nuevo coordinador fallida: {op}")
            print(f"Venta posterior CONFIRMADA con N{nuevo}, epoca={nueva_epoca}", flush=True)
    finally:
        compose("start", f"nodo{lider}")
    vuelto, epoca_final, _ = acuerdo(NODOS, max(NODOS), nueva_epoca, segundos=90)
    print(f"Nodo{lider} reiniciado: coordinador=N{vuelto} epoca={epoca_final}", flush=True)
    return deteccion, convergencia, sum(cuenta.values())


limpiar_fallos()
medidas = [una_vez(i + 1) for i in range(args.repeticiones)]
if len(medidas) > 1:
    print("\nRESUMEN de", len(medidas), "repeticiones")
    for nombre, valores in zip(("Deteccion (ms)", "Convergencia (ms)", "Mensajes"), zip(*medidas)):
        print(f"{nombre}: media={statistics.mean(valores):.0f} min={min(valores)} max={max(valores)}")
print("\nRESULTADO: CAIDA DEL LIDER VERIFICADA.")
