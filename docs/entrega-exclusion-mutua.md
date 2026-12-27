# Entrega del estudiante 02 — Exclusión mutua e inventario

Proyecto integrador de Sistemas Distribuidos: inventario de supermercados.

## Alcance implementado

Se implementaron los tres algoritmos solicitados en la guía, sobre cuatro
procesos Java independientes en Docker que intercambian mensajes por
RabbitMQ. El modo de exclusión mutua se selecciona para todo el clúster;
no se usan los tres algoritmos a la vez para escribir el mismo inventario.

| Algoritmo | Funcionamiento | Mensajes de protocolo |
| --- | --- | --- |
| Servidor centralizado | El coordinador administra una cola FIFO por recurso. El nodo solicita, obtiene un permiso y libera después de la sección crítica. | REQUEST, GRANT, RELEASE: 3 por entrada exitosa. |
| Ricart y Agrawala | Cada nodo solicita permiso a los demás. La prioridad es la pareja (marca lógica de solicitud, ID de nodo). Entra solo tras recibir todas las respuestas. | REQUEST y REPLY: 2(N-1) por entrada exitosa; 6 con N=4. |
| Anillo de Token | Un token único por recurso circula N1 → N2 → N3 → N4 → N1. Solo el poseedor entra; transfiere después de salir. | TOKEN: variable según los saltos del anillo. |

Recurso protegido: `productoId:sucursalId`. Una venta real se realiza
dentro de la sección crítica y se envía a `ms-inventario` por RabbitMQ.
La autoridad de escritura es PostgreSQL; H2 almacena la réplica local
de consulta de cada nodo. La venta y su evento Outbox se confirman en
una misma transacción. Solo se descuenta si hay unidades suficientes.

- `ventaId`: identifica una venta lógica (se conserva al repetirla).
- `permisoId`: identifica un intento de sección crítica.
- `epoca`: identifica la autoridad de escritura vigente.
- `eventoId`: identifica la actualización de inventario para deduplicarla.
- `version`: incrementa únicamente al producirse un cambio de stock.

## Ubicación de las implementaciones

Dentro de `nodo-coordinacion/src/main/java/ec/edu/inventario/nodo/`:

| Componente | Archivo o paquete |
| --- | --- |
| Permisos centralizados | exclusionmutua/centralizado/CentralizadoService.java y TablaPermisos.java |
| Ricart y Agrawala | exclusionmutua/ricartagrawala/RicartAgrawalaService.java y EstadoRicartAgrawala.java |
| Anillo de Token | exclusionmutua/tokenring/TokenRingService.java y EstadoTokenRing.java |
| Mensajería compartida | mensajeria/Mensaje.java y MensajeriaService.java |
| Lamport provisional | mensajeria/RelojLogico.java |
| Integración de elección | coordinador/CoordinadorActual.java y CoordinadorFijo.java |
| Cliente de ventas | inventario/InventarioClient.java |
| Proyección de inventario | replica/ReplicaService.java y ReplicaListener.java |

Dentro de `ms-inventario/src/main/java/ec/edu/inventario/stock/`:

| Componente | Archivo o paquete |
| --- | --- |
| Validación y descuento | service/InventarioService.java |
| Autoridad persistente y fencing | service/ControlEscrituraService.java |
| Recepción de venta y RPC de control | mensajeria/InventarioListener.java y ControlInventarioListener.java |
| Outbox transaccional | outbox/OutboxService.java y OutboxPublisher.java |

Los esquemas SQL se encuentran en `src/main/resources/schema.sql` de
cada microservicio. Los endpoints REST están en los paquetes `api`.

## Acuerdos de integración

### María — sincronización y catálogo

Conservar la API de `RelojLogico`: `envio()`, `recepcion(long remoto)`
y `actual()`. Ricart y Agrawala reserva una prioridad lógica una sola
vez por solicitud con `envio()` y la incluye en `datos.prioridad` en
todos sus REQUEST. El campo `lamport` de cada mensaje de transporte
puede ser mayor, pero no sustituye la prioridad de la solicitud.
La recepción debe actualizar el reloj antes de entregar el mensaje
al manejador. El reloj físico virtual para Cristian y Berkeley no
debe sustituir el reloj lógico ni modificar los identificadores de
prioridad. Las mediciones existentes usan el mismo reloj físico del
host, no los relojes virtuales; las comparaciones entre hosts requerirían
otro método de medición.

Acordar identificadores de producto y sucursal con `ms-catalogo`;
el inventario ya trabaja con `productoId` y `sucursalId`. Los eventos
de stock y el RPC de inventario tienen DTOs propios, distintos de
`Mensaje`; si se requiere instrumentar Lamport también en ellos,
coordinar el cambio en productor y consumidor.

### Mateo — elección y panel

El punto de extensión es la interfaz `CoordinadorActual.actual()`,
que devuelve `Estado(nodoId, epoca)`. Actualmente el proveedor es
`CoordinadorFijo`. No basta cambiar el número del líder: antes de
habilitar el nuevo coordinador, debe realizarse la transición segura de
época y bloquear la admisión de nuevas operaciones durante el cambio.
Los permisos y colas centralizadas de una época anterior no se
reutilizan como permisos de la nueva época. La autoridad durable de
`ms-inventario` rechaza comandos obsoletos.

RPC de control: exchange `inventario.escrituras`, routing key
`control.epoca`, cola `inventario.control`. Acciones CONSULTAR,
SUSPENDER y ACTIVAR. Ver contrato completo en
[fase07-fencing.md](fase07-fencing.md).

Los algoritmos Ricart y Agrawala y Anillo de Token no dependen de un
líder para dar acceso: requieren una membresía fija y una época de ensayo.
La elección por anillo no es el anillo de token de exclusión mutua.
Un fallo puede bloquear esos protocolos; no crear permisos ni tokens
alternativos por timeout. La recuperación segura y la reconfiguración
de membresía no están implementadas.

Panel: consultar estados, auditoría y réplicas con los endpoints de
abajo. Para observar mensajes, usar un mecanismo de observación
separado; un consumidor nuevo de `inventario.nodo.i` competiría por los
mensajes destinados al nodo. La inyección de fallos no debe dar permisos
extra ni saltarse las validaciones.

### Alexander — consenso e integración

Reutilizar los cuatro procesos existentes y el contrato `Mensaje`.
La comunicación entre nodos usa exchange directo durable
`inventario.nodos`, routing key `nodo.<id>` y cola
`inventario.nodo.<id>`. Cada envío tiene su propio `id`; una operación
puede correlacionar varios mensajes con `operacionId`. MensajeriaService
entrega mensajes no diagnósticos a manejadores locales `@EventListener`.
Los manejadores deben filtrar su algoritmo (p. ej. CONSENSO, ELECCION,
RELOJES), origen, época y tipo según el protocolo.

Consenso bizantino y exclusión mutua son responsabilidades diferentes.
No aplicar votos de consenso directamente sobre las réplicas ni permitir
que un nodo simulado como traidor cambie la autoridad de escritura
sin una transición validada. El fencing actual asume procesos de confianza:
no es una prueba de resistencia bizantina ni autentica permisos
criptográficamente. El Gateway debe dirigir ventas a los nodos de
coordinación, no saltarse los permisos llamando directamente a la base
o a la cola de escritura.

## API de pruebas y monitoreo

| Destino local | Método y ruta | Función |
| --- | --- | --- |
| 8081–8084 | GET /api/nodo | Identidad y reloj lógico |
| 8081–8084 | POST /api/{modo}/ventas | Solicitud de venta |
| 8081–8084 | GET /api/{modo}/solicitudes/{id} | Estado de operación |
| 8081–8084 | GET /api/{modo}/auditoria?recurso=... | Mensajes y actividad del recurso; en centralizado consultar al líder |
| 8081–8084 | GET /api/replica/stock/{producto}/{sucursal} | Réplica local |
| 8081–8084 | GET /api/replica/eventos/{id} | Evento recibido y reentregas |
| 8085 | GET /api/inventario/stock/{producto}/{sucursal} | Stock autorizado |
| 8085 | GET /api/inventario/control | Época, coordinador, modo y habilitación |
| 8085 | GET /api/inventario/outbox/{producto}/{sucursal} | Eventos y confirmaciones |
| 15672 | RabbitMQ Management | Exchanges, colas, mensajes y consumidores |

Valores de `{modo}`: `centralizado`, `ricart-agrawala`, `token-ring`
(solo está habilitado el controlador correspondiente al modo activo).
Ejemplo de venta:

```json
{"recurso":"SKU-001:S1","ventaId":"b293c39b-6ebb-4690-8264-e2cc83dad8bb","cantidad":1}
```

El recurso debe existir. Para pruebas de Token Ring se inicia el token
en el nodo de menor ID y se retira una vez drenado el trabajo.
Los endpoints de pruebas están pensados para Docker local y no incluyen
autenticación de producción.

## Evidencias reales obtenidas hasta la fase 08

El 27/12/2026 se verificó la compilación de ambos microservicios y
las 12 pruebas unitarias del nodo (0 fallos, 0 errores). Se constató
comunicación PING/PONG en 4 de 4 enlaces de diagnóstico. En las pruebas
previas de exclusión mutua, cuatro operaciones concurrentes completaron
sin solapamiento; el centralizado y Ricart y Agrawala registraron 12
y 24 mensajes respectivamente. Token Ring registró cuatro saltos en
la ejecución observada. El número de saltos puede variar.

En las pruebas previas de ventas reales con los algoritmos, dos ventas
concurrentes de la última unidad produjeron una confirmación y un rechazo;
al repetir una misma venta, solo se realizó un descuento.
En la fase 07 se probó el fencing manual: N4, época 1, pasó a N3,
época 2. El permiso antiguo fue rechazado sin modificar stock; una
activación obsoleta respondió HTTP 409 y la venta con la nueva época
dejó el stock en 0 y la versión en 2.

**Evidencia de Outbox y réplicas (fase 08; modo CENTRALIZADO, N3,
época 2; recurso SKU-001:S1-outbox-2ce47d4c):**

| Prueba | Resultado observado |
| --- | --- |
| Inicialización | Cuatro réplicas con stock 3, versión 0. |
| N4 desconectado | Venta confirmada, stock 2, versión 1 en N1–N3; 1 mensaje pendiente y 0 consumidores en inventario.replica.4. |
| N4 se incorpora | Stock 2, versión 1 recuperados sin repetir la venta. |
| Evento repetido | Los 4 nodos ignoraron el duplicado y conservaron stock 2. |
| Reentrega antigua | Las 4 réplicas conservaron versión 1. |
| Venta repetida y rechazada | PostgreSQL conservó stock 2, versión 1; Outbox con 2 eventos (inicialización y una venta). |
| Reinicio N4 | Conservó stock, versión y registro del evento. |

Resultado del guion: **6/6 escenarios de Outbox y replicación verificados**.
El evento de la actualización fue
`0101b6cd-ee2b-4568-aa50-b946963b1b0b`.

Las pruebas finales del 27/12/2026 confirmaron los seis escenarios
de ventas con PostgreSQL, Outbox y las cuatro réplicas.

| Algoritmo | Escenarios aprobados | Réplicas sincronizadas |
| --- | --- | --- |
| Centralizado | 2/2 | 4/4 |
| Ricart y Agrawala | 2/2 | 4/4 |
| Anillo de Token | 2/2 | 4/4 |

En los tres algoritmos se evitó la sobreventa y el descuento duplicado.

## Ejecución y regresión

```bash
mvn -f nodo-coordinacion/pom.xml clean package
mvn -f ms-inventario/pom.xml clean package
python3 pruebas/control-escrituras.py estado
```

Al iniciar una instalación nueva, `docker compose up -d --build`
usa por defecto N4, época 1 y CENTRALIZADO. Si existe una instalación
anterior, usar la época y modo persistentes (consultar control); no
se reinician al modificar variables de entorno. Si está apagada,
arrancar con el último estado conocido y consultar antes de vender.
No usar `docker compose down -v`.

En cada modo:

```bash
bash pruebas/probar-rabbitmq.sh
python3 pruebas/probar-ventas.py CENTRALIZADO
```

Para cambiar de modo, haber terminado todas las operaciones y retirado
los tokens del ensayo. Usar el comando de cambio y luego el comando
de Docker Compose que imprime, con la nueva época:

```bash
python3 pruebas/control-escrituras.py cambiar RICART_AGRAWALA 3 --ensayo-drenado
# Ejecutar manualmente el comando de compose impreso.
bash pruebas/probar-rabbitmq.sh
python3 pruebas/probar-ventas.py RICART_AGRAWALA

python3 pruebas/control-escrituras.py cambiar TOKEN_RING 3 --ensayo-drenado
# Ejecutar manualmente el comando de compose impreso.
bash pruebas/probar-rabbitmq.sh
python3 pruebas/probar-ventas.py TOKEN_RING

python3 pruebas/control-escrituras.py cambiar CENTRALIZADO 3 --ensayo-drenado
# Ejecutar manualmente el comando de compose impreso.
```

## Alcance de las garantías

La guía exige todos los algoritmos e integración global. Esta entrega
cubre exclusión mutua y el inventario; la elección automática, los
relojes físicos y el consenso de los compañeros quedan pendientes de
integración. Se utiliza una base de escritura y un broker únicos, sin
alta disponibilidad. Las réplicas son eventualmente consistentes de
lectura, no almacenes multimaestro. Los eventos pueden entregarse más de
una vez y la aplicación los deduplica. Las pruebas simulan caída de un
nodo, reentregas y prevención de permisos obsoletos; no garantizan
progreso con pérdida de token, particiones o caída del almacén principal.
