# Fase 08: Outbox transaccional y réplicas de inventario

## Decisión de arquitectura

El inventario principal en PostgreSQL continúa siendo la fuente autorizada
de escrituras. Los cuatro procesos de coordinación mantienen proyecciones
locales de solo lectura en H2, cada una en su propio volumen Docker. No
se requiere ejecutar cuatro servidores de base de datos adicionales.
El inventario se consulta por la misma clave `productoId:sucursalId`.
Las réplicas no otorgan permisos ni autorizan ventas.

## Flujo

1. El nodo adquiere el permiso por el algoritmo de exclusión mutua activo.
2. `ms-inventario` valida el fencing y el identificador de venta. En la
   misma transacción PostgreSQL descuenta el stock (si existe suficiente)
   y registra un evento en `outbox_evento`.
3. Un publicador periódico obtiene eventos pendientes, publica mediante
   RabbitMQ (exchange fanout durable `inventario.eventos`) y marca el
   evento publicado únicamente después de la confirmación positiva y
   sin devolución por falta de enrutamiento. Si falla, mantiene el
   evento pendiente para reintentar.
4. RabbitMQ entrega una copia a cada cola durable `inventario.replica.<id>`.
   Las colas se declaran incluso para los miembros desconectados.
5. Cada réplica aplica el stock absoluto y su versión en una transacción
   local. Registra el UUID del evento para que una reentrega no vuelva
   a modificar las existencias. Una versión anterior o igual a la local
   no se aplica. El consumidor confirma al terminar la transacción.

La inicialización de stock también produce un evento de versión cero.
Para existencias anteriores a esta fase, al arrancar se registra una
instantánea de su estado actual si esa versión no existía en Outbox.
No se reconstruye el historial anterior.

## Pruebas

Conservar la época y el coordinador persistentes vigentes. Por ejemplo,
si se completó la prueba de fencing anterior con N3 y época 2:

```bash
mvn -f nodo-coordinacion/pom.xml clean package
mvn -f ms-inventario/pom.xml clean package
COORDINATOR_ID=3 CLUSTER_EPOCH=2 MUTEX_ALGORITHM=CENTRALIZADO docker compose up -d --build
bash pruebas/probar-rabbitmq.sh
python3 pruebas/probar-outbox-replicas.py
```

Si el control es diferente, consultar
`python3 pruebas/control-escrituras.py estado` y sustituir esos valores.
No eliminar volúmenes. El guion escoge un nodo que no es el coordinador,
lo detiene durante una venta y lo restaura; después verifica reentregas,
stock persistente, ausencia de eventos para ventas duplicadas o rechazadas
y el mantenimiento de la réplica tras reiniciar el nodo. Ejecutarlo sin
otras pruebas concurrentes. Las credenciales RabbitMQ son las locales
de desarrollo del compose.

Consultas para el panel:
- Principal: GET /api/inventario/stock/{producto}/{sucursal} (8085).
- Outbox: GET /api/inventario/outbox/{producto}/{sucursal} (8085).
- Réplica: GET /api/replica/stock/{producto}/{sucursal} (8081–8084).
- Evento aplicado y reentregas: GET /api/replica/eventos/{id} (8081–8084).

## Alcance y límites

La publicación y entrega son de tipo al menos una vez; las reentregas
son seguras mediante idempotencia. La réplica puede estar desactualizada
temporalmente (consistencia eventual). Los ensayos conservan RabbitMQ y
PostgreSQL activos; no demuestran disponibilidad si se pierde el broker,
la base principal, el disco o una cola. La pérdida de una réplica y su
volumen tampoco se repara automáticamente con este mecanismo. No crear
más nodos sin adaptar la configuración y estrategia de inicialización.
La elección automática de coordinador y la transición de época deben
integrarse con el estudiante 03; no se generan líderes o tokens nuevos
automáticamente al detectar fallos. Los endpoints de pruebas son para
el laboratorio y no están destinados a exponerse a Internet.
