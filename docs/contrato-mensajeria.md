# Fase 2: comunicación entre nodos

> Este documento describe el punto de partida histórico. Para el contrato
> vigente de exclusión mutua, inventario y coordinación, consultar
> [entrega-exclusion-mutua.md](entrega-exclusion-mutua.md) y las fases 03–08.

## Uso
Desde la raíz del repositorio:

```bash
mvn -f nodo-coordinacion/pom.xml clean package
docker compose up -d --build
docker compose ps
bash pruebas/probar-rabbitmq.sh
docker compose logs --no-color nodo1 nodo2 nodo3 nodo4
```

Cada contenedor ejecuta su propio proceso Java y conserva su propio estado.
Puertos HTTP locales 8081 a 8084; RabbitMQ Management en 15672.
Credenciales únicamente para el entorno local: inventario / inventario_dev.
El intercambio de mensajes entre nodos utiliza RabbitMQ, no HTTP.

## Propuesta de contrato compartido
- Identidad numérica por proceso: N1...N4; membresía de ensayo CLUSTER_NODES.
- Exchange directo durable: inventario.nodos.
- Cola durable del nodo i: inventario.nodo.i.
- Routing key: nodo.i.
- Mensajes serializados como texto JSON con campos id (UUID único por envío),
  operacionId (UUID correlacionado), algoritmo, tipo, origen, destino, lamport,
  epoca, recurso y datos (objeto).
- Recurso de inventario propuesto: productoId:sucursalId, ambos estables.
- epoca=0 y recurso vacío solo para diagnóstico. La validación de permisos de
  venta y de épocas todavía no se implementa.

El tipo de algoritmo debe determinar el manejador de los mensajes específicos.
Categorías previstas: CENTRALIZADO, RICART_AGRAWALA, TOKEN_RING, RELOJES,
ELECCION, CONSENSO, DIAGNOSTICO. No se activan los tres protocolos de exclusión
mutua simultáneamente para un mismo ensayo.

## Estado
Esta fase implementa únicamente RabbitMQ, un diagnóstico PING/PONG y un reloj
lógico temporal en memoria. La aplicación actualiza el reloj al enviar y recibir.
María podrá sustituir RelojLogico conservando la interfaz envio/recepcion/actual.
No hay todavía persistencia de inventario, fencing, outbox, réplica, algoritmos de
exclusión mutua, detección de fallos, confirmaciones de publicación robustas ni
recuperación de mensajes/token. No utilizar en producción. Los PING se conservan
en memoria durante el ensayo y la prueba requiere que los cuatro nodos estén vivos.
Los mensajes de otros algoritmos todavía no tienen manejadores: no enviarlos.
El puerto HTTP es solo para diagnóstico y pruebas. Las colas y los mensajes pueden
reentregarse; los algoritmos deberán manejar duplicados explícitamente.
