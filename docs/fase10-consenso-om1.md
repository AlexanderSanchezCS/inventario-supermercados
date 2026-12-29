# Fase 10: consenso bizantino OM(1)

## Selección y alcance

Se eligió OM(1), el algoritmo de Lamport, Shostak y Pease para un comandante
y tres tenientes. El ensayo usa cuatro procesos: `N = 4` y tolera `f = 1`
nodo traidor, por lo que satisface `N >= 3f + 1`. Esta fase implementa una
ronda de consenso para acordar un ajuste de inventario; no cambia el protocolo
de exclusión mutua ni la autoridad de escritura.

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

Con cuatro nodos hay **9 mensajes por ronda**: 3 `ORDEN` y 6 `REENVIO`.
Los mensajes se correlacionan con `operacionId`; se filtran por algoritmo,
comandante, recurso y época.

## Endpoints de ensayo

Disponibles en cada nodo, con su puerto local correspondiente entre 8081 y
8084:

| Método y ruta | Función |
|---|---|
| `POST /api/consenso/ajustes` | Inicia una ronda en el coordinador. JSON: `{"recurso":"SKU-001:S1","ajuste":-3}`. Responde `202` con el `operacionId`. |
| `GET /api/consenso/ajustes/{id}` | Consulta valores recibidos y decisión de la ronda en ese nodo. |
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

Verificación distribuida ejecutada el 28/12/2026:

| Escenario | Resultado observado en los tenientes | Conclusión |
|---|---|---|
| Todos leales | N1, N2 y N3 reciben tres valores `-3` y deciden `-3` | Acuerdo sobre la propuesta |
| Teniente N2 traidor | N1 recibe `-2,-3,-3`; N3 recibe `-3,0,-3`. Los tenientes leales deciden `-3` | La mentira de N2 no cambia la mayoría de los leales |
| Comandante N4 traidor | Cada teniente recibe tres valores distintos; N1, N2 y N3 deciden `0` | Los leales coinciden en `SIN_AJUSTE` |

Comandos de compilación y prueba:

```bash
mvn -f nodo-coordinacion/pom.xml clean package
mvn -f ms-inventario/pom.xml clean package
docker compose up -d --build
docker compose ps
python3 pruebas/probar-om1.py
```

## Límites y reglas de integración

- El ensayo no usa firmas criptográficas ni autentica los mensajes ante
  procesos maliciosos; `TRAIDOR` es una simulación dentro del proceso.
- Las rondas se guardan en memoria local y el coordinador fijo no elige ni
  cambia automáticamente ante una caída.
- Una decisión de OM(1) **no se aplica automáticamente** a PostgreSQL ni a las
  réplicas H2. Consenso y exclusión mutua son responsabilidades separadas.
- Un ajuste solo debe llegar a la autoridad `ms-inventario` como una operación
  ordinaria protegida por el algoritmo de exclusión mutua activo, con la época
  y el fencing validados. El Gateway tampoco debe escribir directamente en
  PostgreSQL ni en la cola de escritura.

La propuesta de integración completa queda pendiente de confirmación: reunir
las decisiones de los tenientes, rechazar la ronda si no hay una decisión
leal común distinta de `SIN_AJUSTE`, y ejecutar el ajuste aceptado como una
operación normal dentro de la exclusión mutua. Este documento no introduce
ese cambio de comportamiento.
