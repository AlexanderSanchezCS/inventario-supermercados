# Fase 4: Ricart y Agrawala

## Seleccionar el algoritmo
Ejecutar desde la raíz. Cambiar el modo únicamente con todos los ensayos
terminados y sin permisos activos ni mensajes pendientes del protocolo.

```bash
mvn -f nodo-coordinacion/pom.xml clean package
MUTEX_ALGORITHM=RICART_AGRAWALA docker compose up -d --build
bash pruebas/probar-rabbitmq.sh
python3 pruebas/probar-ricart-agrawala.py
```

Para volver al servidor centralizado:

```bash
MUTEX_ALGORITHM=CENTRALIZADO docker compose up -d
python3 pruebas/probar-centralizado.py
```

El modo se configura en todos los nodos; solo se activa el controlador y el
servicio de exclusión mutua seleccionados. Otros algoritmos del equipo no
dependen de esta selección. No se deben mezclar modos entre nodos ni cambiar
el modo durante una ejecución. Este cambio de modo no es recuperación de fallos.

## Lógica
1. La solicitud local se encola por producto:sucursal; solo existe una solicitud
   local activa por recurso y nodo.
2. Se reserva una marca lógica única utilizando RelojLogico.envio(). Se difunde
   REQUEST a todos los demás procesos con esa misma prioridad. El campo lamport
   de cada mensaje de transporte se actualiza por separado, como siempre.
3. Un receptor libre responde REPLY inmediatamente. Si está en su sección
   crítica, difiere la respuesta. Si también está solicitando, compara
   (prioridad, nodoId): difiere si su petición es anterior, responde si la
   petición remota es anterior.
4. Solo se entra al recibir un REPLY de cada otro miembro. Las respuestas
   repetidas no cuentan dos veces; las destinadas a otra operación no cuentan.
5. Al salir de la sección crítica, se envían las respuestas diferidas. No hay
   mensaje RELEASE en este algoritmo. Luego puede empezar el siguiente pedido
   local para el recurso.

## Integración
Algoritmo RICART_AGRAWALA, tipos REQUEST y REPLY. Campo datos.prioridad
(número entero positivo) en REQUEST. Se conserva el mismo operacionId durante
la difusión; cada envío tiene un id de mensaje diferente.
No se consulta al líder de Bully. La época de ensayo identifica una membresía
fija; no se modifica automáticamente al detectar fallos. RelojLogico es el
punto de integración con María. La prioridad permanece fija aunque el reloj
lógico de cada proceso siga avanzando.
Los mensajes llegan al manejador @EventListener vía MensajeriaService.
HTTP sirve únicamente para iniciar solicitudes y consultar evidencias.

## Prueba y límites
Con 4 nodos, 3 REQUEST y 3 REPLY por entrada exitosa: 6 mensajes. Cuatro
solicitudes al mismo recurso deben producir 24 mensajes de protocolo;
no contar las consultas HTTP ni la mensajería PING/PONG. El script verifica
los orígenes, destinos, IDs correlacionados y prioridades; también compara los
intervalos de la sección crítica en el reloj físico compartido del host.
La sección crítica todavía es simulada. El estado y la deduplicación están
en memoria. No hay reconfiguración de membresía, reintento fiable, fencing
ni recuperación ante reinicio. Con un nodo caído o un REPLY perdido, la
solicitud puede bloquearse: nunca se otorga acceso por timeout. El ensayo
debe realizarse sin fallos y con todos los nodos participantes. Para
reactivar después de un fallo se requiere un procedimiento seguro de
recuperación que todavía no está implementado.
