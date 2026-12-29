#!/usr/bin/env python3
"""Prueba de ms-catalogo: consultas, altas, errores 400/404/409, baja lógica y validación.

Requiere: docker compose up -d --build postgres-catalogo ms-catalogo
Uso: python3 pruebas/probar-catalogo.py
"""
import json
import sys
import urllib.error
import urllib.request
import uuid

CATALOGO = 8086
SUFIJO = uuid.uuid4().hex[:8]
PRODUCTO = f"SKU-PRUEBA-{SUFIJO}"   # nuevo en cada ejecución: no choca con corridas previas
SUCURSAL = f"S-PRUEBA-{SUFIJO}"
fallos = []
casos = 0


def api(metodo, ruta, cuerpo=None):
    """Devuelve (codigo HTTP, cuerpo JSON) también para respuestas de error."""
    datos = None if cuerpo is None else json.dumps(cuerpo).encode()
    req = urllib.request.Request(
        f"http://127.0.0.1:{CATALOGO}/api/catalogo/{ruta}",
        data=datos, headers={"Content-Type": "application/json"}, method=metodo
    )
    try:
        with urllib.request.urlopen(req, timeout=5) as respuesta:
            return respuesta.status, json.load(respuesta)
    except urllib.error.HTTPError as e:
        cuerpo = e.read()
        return e.code, json.loads(cuerpo) if cuerpo else None


def caso(nombre, condicion, detalle=""):
    global casos
    casos += 1
    if condicion:
        print(f"OK    {nombre}")
    else:
        print(f"ERROR {nombre} {detalle}")
        fallos.append(nombre)


def ids(lista, campo):
    return {e[campo] for e in lista}


try:
    codigo, productos = api("GET", "productos")
except (urllib.error.URLError, OSError) as e:
    sys.exit(f"ERROR: ms-catalogo no responde en el puerto {CATALOGO} ({e})")

# 1. Consultas y datos semilla (IDs que usan los demás scripts de pruebas).
caso("Listar productos incluye SKU-001", codigo == 200 and "SKU-001" in ids(productos, "productoId"))
codigo, sucursales = api("GET", "sucursales")
caso("Listar sucursales incluye S1 en Loja",
     codigo == 200 and any(s["sucursalId"] == "S1" and s["ciudad"] == "Loja" for s in sucursales))
codigo, activos = api("GET", "productos?activo=true")
caso("Filtro ?activo=true solo devuelve activos", codigo == 200 and all(p["activo"] for p in activos))

# 2. Alta de un producto nuevo.
nuevo = {"productoId": PRODUCTO, "nombre": "Avena en hojuelas 500 g", "categoria": "Cereales", "precio": 1.85}
codigo, creado = api("POST", "productos", nuevo)
caso("Crear producto nuevo (201)", codigo == 201 and creado["activo"] is True, f"{codigo} {creado}")
codigo, leido = api("GET", f"productos/{PRODUCTO}")
caso("Consultar producto creado (200)", codigo == 200 and leido["nombre"] == nuevo["nombre"], f"{codigo} {leido}")

# 3. Errores.
codigo, r = api("POST", "productos", dict(nuevo, productoId="SKU:INVALIDO"))
caso("ID con ':' rechazado (400)", codigo == 400 and "error" in r, f"{codigo} {r}")
codigo, r = api("GET", "productos/SKU%20001")
caso("ID con espacio en la ruta rechazado (400)", codigo == 400, f"{codigo} {r}")
codigo, r = api("POST", "productos", dict(nuevo, productoId=f"SKU-NEG-{SUFIJO}", precio=-1))
caso("Precio negativo rechazado (400)", codigo == 400, f"{codigo} {r}")
codigo, r = api("POST", "productos", nuevo)
caso("Producto duplicado (409)", codigo == 409 and "error" in r, f"{codigo} {r}")
codigo, r = api("GET", "productos/SKU-NO-EXISTE")
caso("Producto inexistente (404)", codigo == 404 and "error" in r, f"{codigo} {r}")
codigo, r = api("DELETE", "productos/SKU-NO-EXISTE")
caso("Baja de producto inexistente (404)", codigo == 404, f"{codigo} {r}")

# 4. Actualización.
codigo, r = api("PUT", f"productos/{PRODUCTO}", {"nombre": "Avena en hojuelas 500 g",
                                                 "categoria": "Cereales", "precio": 1.95})
caso("Actualizar precio (200)", codigo == 200 and float(r["precio"]) == 1.95, f"{codigo} {r}")

# 5. Validar antes de la baja.
codigo, v = api("GET", f"validar/{PRODUCTO}/S1")
caso("Validar producto y sucursal activos", codigo == 200 and v["valido"] is True
     and v["recurso"] == f"{PRODUCTO}:S1", f"{codigo} {v}")

# 6. Baja lógica.
codigo, r = api("DELETE", f"productos/{PRODUCTO}")
caso("Baja logica devuelve activo=false (200)", codigo == 200 and r["activo"] is False, f"{codigo} {r}")
codigo, r = api("GET", f"productos/{PRODUCTO}")
caso("Producto dado de baja sigue consultable", codigo == 200 and r["activo"] is False, f"{codigo} {r}")
codigo, activos = api("GET", "productos?activo=true")
caso("Producto dado de baja no aparece en ?activo=true", PRODUCTO not in ids(activos, "productoId"))
codigo, r = api("DELETE", f"productos/{PRODUCTO}")
caso("Repetir la baja es idempotente (200)", codigo == 200 and r["activo"] is False, f"{codigo} {r}")

# 7. Validar después de la baja y con datos inexistentes.
codigo, v = api("GET", f"validar/{PRODUCTO}/S1")
caso("Validar producto dado de baja: no valido", codigo == 200 and v["valido"] is False
     and v["productoExiste"] is True and v["productoActivo"] is False, f"{codigo} {v}")
codigo, v = api("GET", "validar/SKU-001/S-NO-EXISTE")
caso("Validar sucursal inexistente: no valido", codigo == 200 and v["valido"] is False
     and v["sucursalExiste"] is False, f"{codigo} {v}")
codigo, v = api("GET", "validar/SKU:001/S1")
caso("Validar con ID invalido (400)", codigo == 400, f"{codigo} {v}")

# 8. Sucursales: alta, duplicado y baja.
codigo, r = api("POST", "sucursales", {"sucursalId": SUCURSAL, "nombre": "Sucursal Punzara", "ciudad": "Loja"})
caso("Crear sucursal nueva (201)", codigo == 201, f"{codigo} {r}")
codigo, r = api("POST", "sucursales", {"sucursalId": SUCURSAL, "nombre": "Sucursal Punzara", "ciudad": "Loja"})
caso("Sucursal duplicada (409)", codigo == 409, f"{codigo} {r}")
codigo, r = api("DELETE", f"sucursales/{SUCURSAL}")
caso("Baja logica de sucursal (200)", codigo == 200 and r["activa"] is False, f"{codigo} {r}")
codigo, v = api("GET", f"validar/SKU-001/{SUCURSAL}")
caso("Validar con sucursal dada de baja: no valido", codigo == 200 and v["valido"] is False, f"{codigo} {v}")

print(f"\nCasos: {casos}, fallidos: {len(fallos)}")
if fallos:
    print("ERROR: " + ", ".join(fallos))
    sys.exit(1)
print("OK: ms-catalogo responde segun lo esperado")
