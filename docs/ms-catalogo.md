# ms-catalogo: productos y sucursales

## Función

`ms-catalogo` es la **fuente oficial** de los identificadores que usa el resto del
sistema: `productoId` (por ejemplo `SKU-001`) y `sucursalId` (por ejemplo `S1`).
`ms-inventario` guarda cuánto stock hay; el catálogo dice qué productos y
sucursales existen, cómo se llaman, su precio y si están activos.

Los IDs deben cumplir `[A-Za-z0-9_-]{1,64}`, la misma regla de `ms-inventario`
y de los nodos de coordinación. No admiten `:` porque el recurso protegido por
la exclusión mutua es `productoId:sucursalId`.

## Ejecución

```bash
mvn -f ms-catalogo/pom.xml clean package     # el Dockerfile copia target/ms-catalogo-0.1.0.jar
docker compose up -d --build postgres-catalogo ms-catalogo
python3 pruebas/probar-catalogo.py
```

Puerto local: `127.0.0.1:8086`. Credenciales solo para el entorno local:
`catalogo / catalogo_dev`.

## Base de datos propia

Usa el contenedor `postgres-catalogo` (volumen `catalogo-data`), separado de
`postgres-inventario` (patrón *database per service*): cada microservicio es
dueño de sus datos y los demás acceden a ellos solo mediante su API.
El esquema se crea en cada arranque con `CREATE TABLE IF NOT EXISTS` y los datos
semilla usan `ON CONFLICT DO NOTHING`, así que reiniciar no duplica filas ni
revierte cambios.

| Tabla | Columnas | Reglas |
| --- | --- | --- |
| `producto` | producto_id (PK), nombre, categoria, precio NUMERIC(10,2), activo, creado_en, actualizado_en | precio >= 0; ID validado también con CHECK |
| `sucursal` | sucursal_id (PK), nombre, ciudad, activa, creada_en, actualizada_en | ID validado también con CHECK |

Datos semilla: `SKU-001` a `SKU-010` (arroz, leche, aceite, azúcar, huevos,
fideo, atún, pan, café, detergente) y sucursales `S1` a `S4` en Loja
(Centro, La Tebaida, El Valle, San Sebastián).

## Endpoints

| Método y ruta | Función | Respuestas |
| --- | --- | --- |
| GET /api/catalogo/productos[?activo=true\|false] | Listar productos | 200; 400 si `activo` no es booleano |
| GET /api/catalogo/productos/{id} | Consultar | 200, 400, 404 |
| POST /api/catalogo/productos | Crear `{productoId, nombre, categoria, precio}` | 201, 400, 409 |
| PUT /api/catalogo/productos/{id} | Reemplazar `{nombre, categoria, precio, activo?}` | 200, 400, 404 |
| DELETE /api/catalogo/productos/{id} | Baja lógica (activo=false) | 200 (idempotente), 400, 404 |
| GET/POST/PUT/DELETE /api/catalogo/sucursales... | Lo mismo con `{sucursalId, nombre, ciudad}` y `activa` | Igual |
| GET /api/catalogo/validar/{productoId}/{sucursalId} | ¿Se puede vender? | 200 con `valido`; 400 si un ID es inválido |

Errores en JSON: `{"error": "mensaje"}`, igual que `ms-inventario`.

Ejemplo de `validar`:

```json
{"productoId":"SKU-001","sucursalId":"S1","productoExiste":true,"productoActivo":true,
 "sucursalExiste":true,"sucursalActiva":true,"valido":true,"recurso":"SKU-001:S1",
 "motivo":"Producto y sucursal activos"}
```

`validar` responde 200 aunque el producto no exista: "no se puede vender" es una
respuesta válida a la pregunta, no un error del cliente. Así el consumidor no
tiene que interpretar un 404 y sabe exactamente el motivo.

## Decisiones

- **Baja lógica en vez de borrar:** `operacion_inventario` y las réplicas guardan
  `producto_id` de ventas pasadas. Si se borrara el producto, esas ventas quedarían
  apuntando a un ID que nadie conoce, y otro producto podría reutilizarlo.
  Con `activo=false` deja de venderse pero conserva su historia; se puede reactivar
  con PUT.
- **Validación en dos capas:** el controlador valida el JSON con Bean Validation
  (`@Valid`) y el servicio vuelve a validar las reglas, para que se cumplan aunque
  el servicio se llame desde otro lugar. La base tiene además CHECK.
- **Repositorio como interfaz:** `CatalogoRepositorio` permite probar las reglas del
  servicio con una implementación en memoria, sin PostgreSQL ni Docker.

## Integración prevista

Ninguno de estos enlaces está implementado todavía; ningún módulo existente
llama al catálogo.

- **ms-ventas / API Gateway:** antes de enviar una venta a un nodo de coordinación,
  llamar a `GET /api/catalogo/validar/{p}/{s}`. Si `valido=false`, rechazar la venta
  sin pedir sección crítica (ahorra mensajes de exclusión mutua). Si es válido, usar
  el campo `recurso` como `recurso` de la venta. El precio del catálogo permite
  calcular el total.
- **ms-inventario:** hoy acepta cualquier ID con formato válido. Puede validar
  contra el catálogo al crear stock (`/api/inventario/pruebas/stock`). Si se hace
  por HTTP, inventario depende de que el catálogo esté en línea. La alternativa
  desacoplada es que el catálogo publique eventos (por ejemplo un fanout
  `catalogo.eventos` con Outbox, igual que `inventario.eventos`) y que inventario
  mantenga una copia local de los IDs activos.
- **Nodos de coordinación:** no necesitan conocer el catálogo; reciben el recurso
  `productoId:sucursalId` ya validado.
- **frontend:** mostrar nombres de producto y sucursal en lugar de solo IDs.

Los scripts existentes crean stock en sucursales temporales (`S1-<aleatorio>`)
que no están en el catálogo. Por eso, si inventario empieza a validar contra el
catálogo, esos scripts tendrán que registrar antes sus sucursales temporales.
