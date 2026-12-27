# Fase 5: Anillo de Token

## Ejecutar
Desde la raíz del repositorio, después de terminar el ensayo anterior:

```bash
mvn -f nodo-coordinacion/pom.xml clean package
MUTEX_ALGORITHM=TOKEN_RING docker compose up -d --build
bash pruebas/probar-rabbitmq.sh
python3 pruebas/probar-token-ring.py
```

## Lógica
- Los IDs de CLUSTER_NODES se ordenan numéricamente para formar el anillo.
  Con cuatro miembros: N1 → N2 → N3 → N4 → N1.
- Cada recurso producto:sucursal tiene un token distinto. Solo el menor ID
  puede crear una instancia del token para ese recurso durante el ensayo.
- La API HTTP de inicio y retiro es un control del banco de pruebas, no un
  servidor central que conceda permisos. La circulación entre nodos usa
  exclusivamente RabbitMQ.
- Cada visita del token permite a lo sumo una operación local. Si no hay
  operaciones pendientes, se reenvía al siguiente nodo después de 150 ms.
- Un nodo sin token espera. No puede transferirlo mientras está en la
  sección crítica. Al salir, renuncia al token local antes de transferirlo.
- El salto lógico debe corresponder exactamente a la siguiente visita
  esperada en el receptor. Se verifica origen (vecino anterior), UUID,
  salto y época. Los duplicados de saltos previos no conceden otro permiso.
- Ante el fallo del envío o pérdida del token no se genera otro
  automáticamente. El anillo puede bloquearse. Reiniciar un proceso no
  recupera permisos de forma segura: la recuperación no está implementada.

## Contrato
algoritmo TOKEN_RING, tipo TOKEN. operacionId es el UUID del token, no
el ID de la venta o prueba individual. En datos.salto se incluye el
contador de transferencias. campo recurso = producto:sucursal.
El ID de la operación individual se conserva en la cola local y auditoría.

El token no es el algoritmo de elección por anillo de Mateo; ambos usan
un anillo lógico, pero sus mensajes y finalidades son diferentes. El
token no depende del coordinador de Bully. El reloj físico de todos los
contenedores es compartido y solo se usa para medir los intervalos de
prueba. Se conserva la marca Lamport del transporte de mensajes.

## Ensayo
El script encola una operación en cada nodo antes de iniciar el token.
Verifica que el token único circule por el anillo, que las cuatro
operaciones completen su sección crítica sin solaparse, y que los
saltos enviados tengan una recepción correspondiente. Después solicita
el retiro del token en el primer nodo, cuando no quedan operaciones de
ese banco de pruebas. El número de mensajes TOKEN es variable según
las vueltas sin trabajo. No hay REQUEST/GRANT/RELEASE en el protocolo
distribuido de Token Ring.

El recurso del ensayo es ficticio y único por ejecución. No reutilizar
un recurso cuyo token se haya retirado: el estado se conserva en memoria
y no se propaga un cierre global para nuevas solicitudes.
El retiro controlado se usa exclusivamente tras terminar todos los
clientes; no es una forma de revocar el permiso de otro nodo.
Cambiar el modo solo cuando las operaciones hayan terminado y el token
haya sido retirado. No hay recuperación de token ni reconfiguración
segura de membresía, fencing, transacción de stock o ventas reales en
esta fase. No desplegar como sistema de producción.
