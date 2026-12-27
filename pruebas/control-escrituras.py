#!/usr/bin/env python3
"""Control de ensayos. No recupera fallos ni establece membresía automáticamente."""
import argparse
import json
import urllib.request

p = argparse.ArgumentParser()
sub = p.add_subparsers(dest="accion", required=True)
sub.add_parser("estado")
c = sub.add_parser("cambiar")
c.add_argument("algoritmo", choices=["CENTRALIZADO", "RICART_AGRAWALA", "TOKEN_RING"])
c.add_argument("coordinador", type=int, choices=[1,2,3,4])
c.add_argument("--ensayo-drenado", action="store_true", required=True)
args = p.parse_args()

def api(ruta, cuerpo=None):
    datos = None if cuerpo is None else json.dumps(cuerpo).encode()
    req = urllib.request.Request(f"http://127.0.0.1:8085/api/inventario/control{ruta}",
        data=datos, headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=5) as response:
        return json.load(response)

estado = api("")
if args.accion == "cambiar":
    assert args.ensayo_drenado
    api("/suspender", {"epocaEsperada": estado["epoca"]})
    estado = api("/activar", {"epocaEsperada": estado["epoca"],
        "coordinadorId": args.coordinador, "algoritmo": args.algoritmo})
print(json.dumps(estado, indent=2))
print("COORDINATOR_ID={} CLUSTER_EPOCH={} MUTEX_ALGORITHM={} docker compose up -d".format(
    estado["coordinadorId"], estado["epoca"], estado["algoritmo"]))
