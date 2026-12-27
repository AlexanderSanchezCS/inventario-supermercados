# Fase 7: fencing de época persistente

## Objetivo
La base de datos conserva la autoridad de escritura en una fila de
control_escritura: época, coordinador, modo y habilitada. La configuración
de los contenedores solo inicializa dicha fila si no existe. Reiniciar
ms-inventario o bajar el valor de CLUSTER_EPOCH no retrocede la época.

La venta verifica el estado de control con SELECT ... FOR SHARE y mantiene
ese bloqueo hasta concluir la misma transacción de stock. La suspensión
y la activación utilizan SELECT ... FOR UPDATE, por lo que esperan el fin
de transacciones previas. No se promete impedir una venta ya comprometida
antes de terminar la suspensión.

El cambio es de dos fases:
1. Suspender utilizando la época actual esperada.
2. Activar una nueva época monotónica (actual + 1) y líder elegido, solo
   después de la transición de coordinación segura. Solicitudes obsoletas
   de cambio se rechazan. El control no revoca inventario ya comprometido.
3. Todos los nodos deben actualizar su configuración/estado de permiso
   antes de emitir nuevas operaciones. El inventario rechaza épocas,
   modos o, para CENTRALIZADO, coordinadores que no coincidan.

El comando de venta añade coordinadorId; null para Ricart y Agrawala y
Token Ring. El permisoId por intento y ventaId idempotente se conservan.
El control duradero impide escrituras de una época anterior en el
almacén autorizado; no demuestra autenticidad criptográfica de un permiso
ni seguridad de una elección durante particiones. El sistema es local,
con procesos de confianza. Los cambios manuales del ensayo NO son Bully.

## Integración con Mateo
RPC por RabbitMQ al exchange inventario.escrituras, routing key
control.epoca y cola inventario.control. Comando JSON:
```json
{"accion":"CONSULTAR","epocaEsperada":0,"coordinadorId":null,"algoritmo":null}
```
Acciones: CONSULTAR, SUSPENDER (época esperada), ACTIVAR (época esperada,
coordinadorId, algoritmo). Respuesta: {ok, estado:{epoca,coordinadorId,
algoritmo,habilitada},error}. Solo un integrador autorizado/controlado
debe solicitar la transición tras coordinar la elección y suspender
escrituras. Una comprobación CAS en la base evita dos éxitos para la
misma época esperada. No promover automáticamente por un timeout,
no cambiar la membresía de Ricart o Token Ring con trabajo activo y
no generar otro token al cambiar líder. El proveedor CoordinadorActual
sigue fijo hasta que Mateo implemente el dinámico con protocolo de
transición; luego debe difundirse la época persistente a todos los nodos.

Los endpoints HTTP de control son solo para el banco de ensayos local,
sin autenticación real. No exponer ni utilizar en producción.

## Prueba
Compilar los dos servicios y comenzar con el modo centralizado:

```bash
mvn -f nodo-coordinacion/pom.xml clean package
mvn -f ms-inventario/pom.xml clean package
MUTEX_ALGORITHM=CENTRALIZADO docker compose up -d --build
bash pruebas/probar-rabbitmq.sh
python3 pruebas/probar-fencing.py preparar
```

El script comprueba una venta válida inicial; obtiene y pausa un permiso
real del líder anterior, suspende las escrituras, detiene deliberadamente
el contenedor del líder, activa manualmente una época nueva y reanuda
la venta anterior. Debe quedar stock 1, versión 1, respuesta
PERMISO_INVALIDO. La pausa está disponible solo en el modo centralizado
para esta prueba y tiene un límite que falla cerrado: no libera por
timeout. El antiguo RELEASE puede llegar al reiniciar el nodo y será
rechazado por la época.

El script imprime el comando exacto de Docker Compose para recrear los
nodos con la nueva autoridad persistida. Después de ejecutarlo y
comprobar RabbitMQ, ejecutar:

```bash
python3 pruebas/probar-fencing.py validar
```

La transacción con el permiso de época nueva debe dejar stock 0,
versión 2; el contexto del ensayo se conserva en ~/.cache/inventario-supermercados/fencing.json.
Si una prueba falla, revisar estado y permisos antes de continuar: no
activar a ciegas, no eliminar el volumen PostgreSQL.

Consultar PostgreSQL:
```bash
docker compose exec postgres-inventario psql -U inventario -d inventario -c "SELECT * FROM control_escritura;"
```

## Cambiar modo de ensayo posteriormente
Consultar estado:
```bash
python3 pruebas/control-escrituras.py estado
```
Cuando todos los ensayos estén terminados y el token retirado si aplica:
```bash
python3 pruebas/control-escrituras.py cambiar RICART_AGRAWALA 4 --ensayo-drenado
```
Ejecutar el comando de Compose que imprime, con época y coordinador
correctos. No cambiar solo la variable de modo porque la base de
datos conservará el estado autorizado anterior. La autoridad
persiste en el volumen postgres; no ejecutar docker compose down -v.
