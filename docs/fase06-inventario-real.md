# Fase 6: inventario real con PostgreSQL

## Compilación y ejecución

```bash
mvn -f nodo-coordinacion/pom.xml clean package
mvn -f ms-inventario/pom.xml clean package
MUTEX_ALGORITHM=CENTRALIZADO docker compose up -d --build
bash pruebas/probar-rabbitmq.sh
python3 pruebas/probar-ventas.py CENTRALIZADO
```

Cambiar de algoritmo únicamente cuando todos los ensayos terminaron y el
token de pruebas se retiró, si aplica. Antes de cambiar, verificar el estado
de ventas y colas.

```bash
MUTEX_ALGORITHM=RICART_AGRAWALA docker compose up -d
bash pruebas/probar-rabbitmq.sh
python3 pruebas/probar-ventas.py RICART_AGRAWALA

MUTEX_ALGORITHM=TOKEN_RING docker compose up -d
bash pruebas/probar-rabbitmq.sh
python3 pruebas/probar-ventas.py TOKEN_RING
```

Los scripts de la fase anterior siguen siendo válidos para probar únicamente
la exclusión mutua y comparar el número de mensajes del protocolo sin incluir
RPC de inventario. Para probar el inventario se utiliza el nuevo script.

## Arquitectura y contrato

Cada proceso de coordinación obtiene el permiso usando el algoritmo
seleccionado. Solamente entonces envía un comando al microservicio
ms-inventario mediante RPC RabbitMQ. Este procesa un descuento
transaccional en su propia base PostgreSQL y devuelve el resultado.
El nodo libera el permiso únicamente tras recibir una respuesta
correlacionada y definitiva. Si no hay respuesta o es dudosa, la operación
es ERROR y mantiene el permiso ocupado: nunca se autoriza otra operación
por timeout. No se incorpora aún recuperación de permisos.

- Exchange durable directo: inventario.escrituras.
- Routing key: venta.descontar.
- Cola durable: inventario.ventas.
- Petición JSON: ventaId (UUID idempotente), permisoId (UUID por intento),
  nodo (entero), algoritmo, epoca, productoId, sucursalId, cantidad.
- Respuesta JSON: ventaId, permisoId, estado, stockResultante, version,
  duplicada (booleano). Estados: CONFIRMADA, SIN_STOCK, NO_EXISTE,
  ID_REUTILIZADO, PERMISO_INVALIDO.
- RPC utiliza el mecanismo reply-to de RabbitMQ. HTTP solo inicia ventas
  desde pruebas/cajas, consulta resultados y prepara stock ficticio.
- El ID idempotente de venta es distinto del ID de permiso, lo que permite
  detectar reintentos aunque se obtengan permisos nuevos.

La base contiene una tabla stock con PK compuesta producto_id:sucursal_id
y restricción cantidad >= 0, y una tabla operacion_inventario con PK venta_id.
El registro del identificador y el descuento condicionado se realizan en
una transacción. Se incrementa version únicamente en un descuento exitoso.
Si se repite un ID con los mismos datos se devuelve el resultado anterior
y duplicada=true. Si se reutiliza con datos diferentes, se rechaza sin
descontar. La base no es compartida con otros microservicios.

## Evidencias
- Dos ventas simultáneas y una unidad: 1 CONFIRMADA, 1 SIN_STOCK, stock 0.
- Dos solicitudes del mismo ID y tres unidades: dos respuestas CONFIRMADA,
  una duplicada, un solo descuento, stock 2.
- Consultar en PostgreSQL:

```bash
docker compose exec postgres-inventario psql -U inventario -d inventario -c "SELECT * FROM stock ORDER BY sucursal_id;"
docker compose exec postgres-inventario psql -U inventario -d inventario -c "SELECT venta_id, algoritmo, cantidad, estado, stock_resultante FROM operacion_inventario;"
```

El servicio de inventario responde HTTP en 8085 solo en localhost y PostgreSQL
no publica su puerto. Credenciales de desarrollo únicamente. Cada prueba
crea una sucursal ficticia nueva; no reiniciar ni limpiar la base para ejecutar
otro ensayo. El volumen inventario-data conserva los datos.

## Límites y siguiente integración
Esta fase valida que el comando corresponda al modo, época y membresía
configurados, pero todavía NO implementa la generación persistente de épocas
y fencing ante cambio de líder. Tampoco autentica criptográficamente permisos,
ni implementa Outbox o replicación. Se confía en los nodos del entorno
académico local. Las escrituras de venta entran por RabbitMQ, no se expone un
endpoint HTTP directo de descuento de inventario. El endpoint de inicialización
de stock solo prepara recursos nuevos de prueba. No usar en producción.
