# Fase 3: exclusión mutua por servidor centralizado

## Ejecutar
Desde la raíz:

```bash
mvn -f nodo-coordinacion/pom.xml clean package
docker compose up -d --build
bash pruebas/probar-rabbitmq.sh
python3 pruebas/probar-centralizado.py
docker compose logs --no-color nodo1 nodo2 nodo3 nodo4
```

N4 es el coordinador fijo de esta fase; también puede solicitar acceso, utilizando
su propia cola RabbitMQ igual que los otros nodos. COORDINATOR_ID y CLUSTER_EPOCH
deben ser idénticos en todos los procesos. No modificar mientras existan
operaciones en el cluster. Esta fase no implementa recuperación ante fallos.

## Lógica
1. Un POST de diagnóstico crea una operación y envía REQUEST a N4.
2. N4 pone la solicitud en cola FIFO por recurso producto:sucursal.
3. Si no existe titular, asigna el permiso y envía GRANT.
4. El receptor ejecuta una sección crítica simulada (espera de duración
   configurable) en un hilo de trabajo; después envía RELEASE.
5. N4 valida origen, recurso, operación y época; concede el siguiente permiso.
Una solicitud repetida no vuelve a incorporarse a la cola, y un RELEASE
duplicado o de un nodo incorrecto no libera otro permiso.

## Comunicación
Todos los mensajes REQUEST, GRANT y RELEASE utilizan el exchange y las colas de
la fase 2 con algoritmo CENTRALIZADO. MensajeriaService publica los mensajes
no diagnósticos como eventos de aplicación locales, para ser recibidos por
manejadores @EventListener; las comunicaciones entre procesos siguen siendo
exclusivamente mediante RabbitMQ.

CoordinadorActual es el punto de integración propuesto para Mateo. Reemplazar
CoordinadorFijo por un proveedor dinámico no basta para tolerar fallos: también
se requiere una transición segura de época, fencing persistente en inventario
y recuperación de los permisos. No intentar promover un líder aún.

## Prueba y evidencia
El script envía cuatro solicitudes concurrentes para un mismo recurso ficticio.
Verifica que todos reciban permiso y liberen; compara los intervalos de
ejecución (válido aquí porque los contenedores comparten el reloj del host)
y revisa la secuencia de GRANT y RELEASE del coordinador. El protocolo registra
tres mensajes por solicitud exitosa, sin incluir HTTP ni mensajes diagnósticos.

La sección crítica todavía es una simulación, no una venta real. La auditoría
y las solicitudes conocidas se conservan en memoria durante los experimentos.
No reiniciar nodos o el coordinador durante un ensayo ni iniciar el mismo
recurso con otro protocolo. Si se pierden mensajes, el algoritmo puede quedar
bloqueado; no concede permisos adicionales solo por timeout.
No hay almacenamiento duradero de permisos ni confirmaciones de publicación
robustas aún. No usar para ventas reales ni asumir tolerancia a particiones.
