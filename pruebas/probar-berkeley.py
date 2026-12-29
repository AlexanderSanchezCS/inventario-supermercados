#!/usr/bin/env python3
"""Prueba de Berkeley: ronda manual en el coordinador y relojes antes/despues."""
import json
import time
import urllib.error
import urllib.request

NODOS = (1, 2, 3, 4)


def api(nodo, metodo, ruta):
    req = urllib.request.Request(f"http://127.0.0.1:{8080+nodo}/api/{ruta}", method=metodo)
    with urllib.request.urlopen(req, timeout=10) as respuesta:
        return json.load(respuesta)


def relojes(titulo):
    print(f"\n{titulo}")
    print("  Nodo  desfaseInicial  desfaseActual  lamport")
    for n in NODOS:
        r = api(n, "GET", "reloj")
        print(f"  N{n}   {r['desfaseInicialMs']:>14}  {r['desfaseMs']:>13}  {r['lamport']:>7}")


def sincronizar():
    """Solo el coordinador acepta la ronda; los demas responden 409."""
    fin = time.time() + 30
    while time.time() < fin:
        for n in NODOS:
            try:
                return n, api(n, "POST", "berkeley/sincronizar")
            except urllib.error.HTTPError as e:
                if e.code != 409:
                    raise
            except urllib.error.URLError:
                pass
        time.sleep(2)
    raise RuntimeError("Ningun nodo acepto la ronda: no hay coordinador elegido")


relojes("Relojes ANTES de la ronda (desfase en ms respecto a la hora del host)")
coord, r = sincronizar()
print(f"\nRonda Berkeley del coordinador N{coord} (epoca {r['epoca']})")
print(f"  Diferencias medidas   : {r['diferencias']}")
print(f"  Descartados (atipicos): {r['descartados'] or 'ninguno'}")
print(f"  Promedio              : {r['promedio']} ms")
print(f"  Ajustes enviados      : {r['ajustes']}")
print(f"  Sin respuesta         : {r['sinRespuesta'] or 'ninguno'}")
print(f"  Mensajes / duracion   : {r['mensajes']} mensajes, {r['duracionMs']} ms")
print(f"  Desfases antes        : {r['desfasesAntes']}")
print(f"  Desfases despues      : {r['desfasesDespues']}")
time.sleep(1)
relojes("Relojes DESPUES de la ronda")

despues = list(r["desfasesDespues"].values())
dispersion = max(despues) - min(despues)
print(f"\nDiferencia maxima entre relojes despues de la ronda: {dispersion} ms")
if dispersion > 100:
    raise RuntimeError("Los relojes no quedaron sincronizados")
print("RESULTADO: relojes sincronizados con Berkeley.")
