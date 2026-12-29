# Fase 9: elección de coordinador, fallos y panel

Parte del estudiante 03 (Mateo Rojas). Reemplaza al coordinador fijo de las
fases 03 a 08 y usa el control de época de la [fase 07](fase07-fencing.md).

## Ejecutar

```bash
mvn -f nodo-coordinacion/pom.xml clean package
mvn -f ms-inventario/pom.xml clean package
docker compose up -d --build
bash pruebas/probar-rabbitmq.sh
```

El panel queda en http://localhost:3000. RabbitMQ carga el complemento Web
STOMP desde `rabbitmq/enabled_plugins`.

| Variable | Valor inicial | Uso |
| --- | --- | --- |
| ELECTION_ALGORITHM | BULLY | BULLY, ANILLO o FIJO |
| HEARTBEAT_MS | 1000 | Intervalo entre heartbeats |
| HEARTBEAT_TIMEOUT_MS | 3000 | Tiempo sin mensajes para sospechar de un nodo |

## Mensajes

Usan el contrato `Mensaje` con `algoritmo=ELECCION`. Caducan en la cola al
cumplirse el límite de heartbeat, para que un nodo que reinicia no procese
avisos viejos.

| Tipo | Emisor y destino | Contenido |
| --- | --- | --- |
| HEARTBEAT | Cada nodo a los demás | Coordinador y época que reconoce |
| ELECTION | Bully: a los nodos mayores. Anillo: al sucesor vivo | Anillo: candidato |
| OK | Bully: del nodo mayor al que consulta | |
| COORDINATOR | Bully: del ganador a los menores. Anillo: circula hasta volver | Coordinador y época nueva |

Bully, con N4 caído y cuatro nodos: 11 mensajes en el peor caso (6 ELECTION,
3 OK, 2 COORDINATOR) y 3 en el mejor. El anillo usa Chang y Roberts; con N1
como único iniciador son 8 (5 ELECTION, 3 COORDINATOR).

## Cambio de coordinador

1. Un nodo no recibe mensajes del coordinador durante el límite. Deja de
   admitir operaciones (HTTP 503) e inicia la elección.
2. El ganador pide a `ms-inventario` SUSPENDER y luego ACTIVAR con su
   identificador. La época aumenta en uno.
3. Solo entonces anuncia COORDINATOR con la época nueva.
4. Cada nodo reconoce el anuncio si su época es mayor que la conocida. Las
   solicitudes que no tenían permiso se piden otra vez al nuevo coordinador.
5. Un permiso ya concedido no se traslada: `ms-inventario` lo rechaza.

Si `ms-inventario` no responde, nadie asume y se reintenta cada 2 segundos.
Cuando vuelve un nodo con identificador mayor, inicia una elección y recupera
el cargo con otra época.

Con RICART_AGRAWALA y TOKEN_RING la elección cambia al líder, pero no la
época: esos algoritmos no dependen de él y un cambio con trabajo activo los
bloquearía.

## Código

En `nodo-coordinacion/src/main/java/ec/edu/inventario/nodo/`:

| Archivo | Función |
| --- | --- |
| eleccion/AlgoritmoBully.java | Bully |
| eleccion/AlgoritmoAnillo.java | Anillo |
| eleccion/DetectorFallos.java | Sospecha por tiempo de espera |
| eleccion/ServicioEleccion.java | Heartbeats, vigencia de anuncios y estado |
| eleccion/TransicionEpoca.java | SUSPENDER y ACTIVAR antes de asumir |
| coordinador/CoordinadorDinamico.java | Implementa `CoordinadorActual` |
| fallos/InyectorFallos.java | Descarta o retrasa mensajes entre nodos |
| monitoreo/MonitorMensajes.java | Copia de los mensajes para el panel |

Cambios en código compartido: `MensajeriaService` aplica los fallos y publica
la copia; `CentralizadoService` rechaza solicitudes sin coordinador y reasigna
las pendientes; `TablaPermisos` descarta titulares y colas de épocas pasadas.

## Integración

- **Berkeley (María):** el maestro es `CoordinadorActual.actual()`. El evento
  local `CambioCoordinador` avisa cuando cambia. Consultar antes `disponible()`.
- **Consenso (Alexander):** los mensajes con `algoritmo=CONSENSO` aparecen solos
  en el panel y también se les pueden inyectar fallos.
- **Coordinador manual:** `probar-fencing.py` cambia el líder a mano. Debe
  ejecutarse con `ELECTION_ALGORITHM=FIJO`, también en el comando de Compose
  que imprime.

## API de cada nodo

| Método y ruta | Función |
| --- | --- |
| GET /api/eleccion | Coordinador, época, fase, vecinos e historial |
| POST /api/eleccion/iniciar | Inicia una elección |
| GET, POST, DELETE /api/fallos | Consulta, agrega o quita reglas |
| POST /api/fallos/aislar | Corta la comunicación con los demás nodos |
| GET /api/mensajes | Últimos mensajes, sin heartbeats |

Ejemplo: perder el 30 % de los GRANT que salen del nodo.

```json
{"accion":"DESCARTAR","algoritmo":"CENTRALIZADO","tipo":"GRANT","probabilidad":0.3}
```

Un REQUEST, GRANT o RELEASE perdido deja la operación esperando: el algoritmo
no concede permisos por tiempo. Se destraba con el siguiente cambio de época.

## Pruebas

```bash
python3 pruebas/probar-eleccion.py --repeticiones 5
python3 pruebas/probar-coordinador-caido.py
python3 pruebas/probar-fallos.py
```

La primera detiene al coordinador con `docker compose kill` y mide la
detección y la convergencia. La segunda repite con elección automática el caso
del permiso anterior. La tercera retrasa heartbeats, los pierde y aísla al
coordinador. Las dos últimas requieren MUTEX_ALGORITHM=CENTRALIZADO.

## Límites

- Bully supone canales fiables. Un nodo menor aislado de los demás, pero no de
  `ms-inventario`, puede ganar y cambiar la época. No hay sobreventa, porque la
  época es única, pero las ventas de los otros nodos se rechazan hasta que se
  restaura el enlace.
- No se exige mayoría de nodos vivos.
- La API de fallos y el usuario de RabbitMQ del panel son para el entorno
  local; no deben exponerse.
