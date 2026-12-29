# Fase 10: consenso bizantino OM(1)

## Selección y alcance

Se eligió OM(1), el algoritmo de Lamport, Shostak y Pease para un comandante
y tres tenientes. El ensayo usa cuatro procesos: `N = 4` y tolera `f = 1`
nodo traidor, por lo que satisface `N >= 3f + 1`. Esta fase implementa una
ronda de consenso para acordar una merma. Una decisión distinta de
`SIN_AJUSTE` se aplica como una venta ordinaria por el servidor centralizado;
no cambia la autoridad de escritura ni el protocolo de exclusión mutua.

La implementación usa **Strategy** en `Comportamiento` para separar el envío
leal del envío traidor, y **Observer** mediante `@EventListener` para recibir
mensajes `CONSENSO` publicados por la capa común de mensajería. `EstadoOM1`
mantiene la lógica de una ronda aislada de Spring y RabbitMQ.

El comandante configurado actualmente es N4. La comunicación utiliza el
contrato compartido: exchange directo `inventario.nodos`, colas
`inventario.nodo.<id>` y routing keys `nodo.<id>`. El coordinador y la época
se consultan mediante `CoordinadorActual`; el proveedor es `CoordinadorDinamico`, que actualiza la elección Bully.

## Flujo de una ronda

1. El comandante propone un ajuste para un recurso `productoId:sucursalId`
   y envía un mensaje `ORDEN` a cada teniente.
2. Cada teniente registra el valor recibido directamente del comandante y
   reenvía ese valor a los otros dos tenientes con mensajes `REENVIO`.
3. Cada teniente reúne el valor de `ORDEN` y los dos valores de `REENVIO`.
   Al completar los tres, decide el valor que tenga mayoría estricta.
4. Si ningún valor tiene mayoría, decide `SIN_AJUSTE` (`0`). Los mensajes
   repetidos del mismo origen no cuentan como votos adicionales.
5. Cada teniente envía una sola vez `DECISION` al comandante con su decisión.
   El comandante cuenta una decisión por teniente; una mayoría de dos sobre
   tres con el mismo valor `v` acuerda la aplicación.
6. Si `v` es distinto de cero, el comandante solicita una venta por
   `CentralizadoService.solicitarVenta`, usando el identificador de ronda como
   `ventaId` y la cantidad `-v`. La operación atraviesa REQUEST/GRANT/RELEASE,
   fencing y Outbox. El mismo `ventaId` hace idempotente el descuento.
   Si `v` es `SIN_AJUSTE`, no se envía ninguna solicitud al inventario.

Solo se aceptan mermas entre `-1` y `-1000`; otras propuestas responden HTTP
400. Con cuatro nodos hay **12 mensajes por ronda completa**: 3 `ORDEN`,
6 `REENVIO` y 3 `DECISION`. Los mensajes se correlacionan con `operacionId`;
se filtran por algoritmo, comandante, recurso y época. Los votos repetidos no
cuentan dos veces y la ronda inicia como máximo una solicitud de exclusión
mutua.

El estado `aplicacion` se publica en la vista de la ronda del comandante:
`NO_APLICA`, `PENDIENTE`, `CONFIRMADA`, `SIN_STOCK` o `ERROR`, junto con
`operacionMutex` y `stockResultante` cuando existan. Un `ObjectProvider`
permite ejecutar sin error cuando `CentralizadoService` no está disponible;
en ese modo la ronda queda `NO_APLICA`.

## Endpoints de ensayo

Disponibles en cada nodo, con su puerto local correspondiente entre 8081 y
8084:

| Método y ruta | Función |
|---|---|
| `POST /api/consenso/ajustes` | Inicia una ronda en el coordinador. JSON: `{"recurso":"SKU-001:S1","ajuste":-3}`. Solo admite `-1` a `-1000`; responde `202` con el `operacionId`. |
| `GET /api/consenso/ajustes/{id}` | Consulta valores, decisión y aplicación de la ronda en ese nodo. La aplicación se completa en la vista del comandante. |
| `PUT /api/consenso/traidor?activo=true` | Activa el comportamiento bizantino simulado en ese nodo. |
| `PUT /api/consenso/traidor?activo=false` | Restaura el comportamiento leal. |

Solo el coordinador actual puede proponer. Por ejemplo, con el coordinador N4:

```bash
curl -X POST http://127.0.0.1:8084/api/consenso/ajustes \
  -H 'Content-Type: application/json' \
  -d '{"recurso":"SKU-001:S1","ajuste":-3}'
```

La respuesta contiene un `operacionId`. Consultar ese identificador en N1–N3
para observar `valoresRecibidos` y `decision`. Para activar un traidor en N2:

```bash
curl -X PUT 'http://127.0.0.1:8082/api/consenso/traidor?activo=true'
```

Restaurar todos los nodos a estado leal al terminar. El guion
`python3 pruebas/probar-om1.py`, ejecutado desde la raíz del repositorio,
prepara los comportamientos de cada escenario y los restablece al final.

## Resultados de los escenarios

Verificación distribuida ejecutada el 28/12/2026. El guion crea stock 10 en
ms-inventario antes de cada ronda y comprueba el stock autorizado al terminar:

| Escenario | Decisión de los tenientes leales | Aplicación y stock final |
|---|---|---|
| Todos leales | `-3` | `CONFIRMADA`; stock 10 → 7 |
| Teniente N2 traidor | `-3` | `CONFIRMADA`; stock 10 → 7 |
| Comandante N4 traidor | `0` (`SIN_AJUSTE`) | `NO_APLICA`; stock permanece en 10 |

Comandos de compilación y prueba:

```bash
mvn -f nodo-coordinacion/pom.xml clean package
docker compose up -d --build nodo1 nodo2 nodo3 nodo4 panel
sleep 40
python3 pruebas/probar-om1.py
```

## Límites y reglas de integración

- El ensayo no usa firmas criptográficas ni autentica los mensajes ante
  procesos maliciosos; `TRAIDOR` es una simulación dentro del proceso.
- Las rondas se guardan en memoria local; una caída del proceso pierde su
  estado de consenso. La elección dinámica del coordinador es responsabilidad
  de Bully.
- OM(1) no escribe directamente en PostgreSQL ni en las réplicas H2. La merma
  se envía a `ms-inventario` únicamente desde la sección crítica del
  `CentralizadoService`, con la época y el fencing validados.
- Si dos tenientes acuerdan `SIN_AJUSTE`, si no hay mayoría o si
  `CentralizadoService` no está configurado, no se solicita ningún descuento.
