package ec.edu.inventario.nodo.mensajeria;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ec.edu.inventario.nodo.fallos.InyectorFallos;
import ec.edu.inventario.nodo.monitoreo.MonitorMensajes;
import jakarta.annotation.PreDestroy;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.context.ApplicationEventPublisher;

import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

@Service
public class MensajeriaService {
    private static final Logger log = LoggerFactory.getLogger(MensajeriaService.class);

    private final int nodoId;
    private final Set<Integer> nodos;
    private final String exchange;
    private final RabbitTemplate rabbit;
    private final ObjectMapper json;
    private final RelojLogico reloj;
    private final ApplicationEventPublisher eventos;
    private final InyectorFallos fallos;
    private final MonitorMensajes monitor;
    private final ScheduledExecutorService retrasados =
            Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "mensajes-retrasados"));

    private record Prueba(int destino, String estado) {}
    private final Map<UUID, Prueba> pruebas = new ConcurrentHashMap<>();

    public MensajeriaService(@Value("${cluster.node-id}") int nodoId,
                            @Value("${cluster.nodes}") String nodos,
                            @Value("${cluster.exchange}") String exchange,
                            RabbitTemplate rabbit, ObjectMapper json, RelojLogico reloj,
                            ApplicationEventPublisher eventos, InyectorFallos fallos,
                            MonitorMensajes monitor) {
        this.nodoId = nodoId;
        this.nodos = Arrays.stream(nodos.split(","))
                .map(String::trim).map(Integer::parseInt)
                .collect(Collectors.toUnmodifiableSet());
        if (!this.nodos.contains(nodoId)) {
            throw new IllegalArgumentException("El nodo local debe pertenecer a CLUSTER_NODES");
        }
        this.exchange = exchange;
        this.rabbit = rabbit;
        this.json = json;
        this.reloj = reloj;
        this.eventos = eventos;
        this.fallos = fallos;
        this.monitor = monitor;
    }

    public int nodoId() { return nodoId; }
    public Set<Integer> nodos() { return nodos; }
    public long reloj() { return reloj.actual(); }

    public UUID probar(int destino) {
        if (destino == nodoId || !nodos.contains(destino)) {
            throw new IllegalArgumentException("El destino debe ser otro nodo del cluster");
        }
        UUID operacionId = UUID.randomUUID();
        pruebas.put(operacionId, new Prueba(destino, "PENDIENTE"));
        try {
            enviar("DIAGNOSTICO", "PING", destino, operacionId, 0L, "", Map.of());
        } catch (RuntimeException e) {
            pruebas.remove(operacionId);
            throw e;
        }
        return operacionId;
    }

    public Optional<String> estado(UUID operacionId) {
        return Optional.ofNullable(pruebas.get(operacionId)).map(Prueba::estado);
    }

    public void enviar(String algoritmo, String tipo, int destino, UUID operacionId,
                       long epoca, String recurso, Map<String, Object> datos) {
        enviarConVida(algoritmo, tipo, destino, operacionId, epoca, recurso, datos, 0);
    }

    /** Con vidaMs mayor que 0, el mensaje caduca en la cola si el destino no lo consume. */
    public void enviarConVida(String algoritmo, String tipo, int destino, UUID operacionId, long epoca,
                              String recurso, Map<String, Object> datos, long vidaMs) {
        if (!nodos.contains(destino)) {
            throw new IllegalArgumentException("Nodo destino desconocido: " + destino);
        }
        Mensaje mensaje = new Mensaje(UUID.randomUUID(), operacionId, algoritmo, tipo,
                nodoId, destino, reloj.envio(), epoca, recurso, datos);
        try {
            String cuerpo = json.writeValueAsString(mensaje);
            InyectorFallos.Decision fallo = fallos.evaluar(InyectorFallos.Sentido.SALIDA, mensaje);
            if (fallo.descartar()) {
                log.warn("FALLO_INYECTADO descarta salida {} {} N{} -> N{}", algoritmo, tipo, nodoId, destino);
                monitor.registrar(MonitorMensajes.DESCARTE_SALIDA, mensaje, 0);
                return;
            }
            if (fallo.retrasoMs() > 0) {
                monitor.registrar(MonitorMensajes.RETRASO, mensaje, fallo.retrasoMs());
                retrasados.schedule(() -> publicarRetrasado(mensaje, cuerpo, vidaMs),
                        fallo.retrasoMs(), TimeUnit.MILLISECONDS);
                return;
            }
            publicar(mensaje, cuerpo, vidaMs);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Error al serializar mensaje", e);
        }
    }

    private void publicar(Mensaje m, String cuerpo, long vidaMs) {
        // Se registra antes de publicar para que el panel vea el envío antes que la recepción.
        monitor.registrar(MonitorMensajes.ENVIO, m, 0);
        if (vidaMs > 0) {
            rabbit.convertAndSend(exchange, "nodo." + m.destino(), cuerpo, mensaje -> {
                mensaje.getMessageProperties().setExpiration(Long.toString(vidaMs));
                mensaje.getMessageProperties().setDeliveryMode(MessageDeliveryMode.NON_PERSISTENT);
                return mensaje;
            });
        } else {
            rabbit.convertAndSend(exchange, "nodo." + m.destino(), cuerpo);
        }
        if (esHeartbeat(m)) {
            log.debug("ENVIO HEARTBEAT N{} -> N{}", nodoId, m.destino());
        } else {
            log.info("ENVIO {} {} N{} -> N{} op={} lamport={}", m.algoritmo(), m.tipo(),
                    nodoId, m.destino(), m.operacionId(), m.lamport());
        }
    }

    private void publicarRetrasado(Mensaje m, String cuerpo, long vidaMs) {
        try {
            publicar(m, cuerpo, vidaMs);
        } catch (RuntimeException e) {
            log.error("No se pudo publicar el mensaje retrasado {}", m.id(), e);
        }
    }

    private static boolean esHeartbeat(Mensaje m) {
        return "HEARTBEAT".equals(m.tipo());
    }

    @PreDestroy
    public void cerrar() {
        retrasados.shutdownNow();
    }

    @RabbitListener(queues = "${cluster.queue}")
    public void recibir(String cuerpo) throws JsonProcessingException {
        Mensaje mensaje = json.readValue(cuerpo, Mensaje.class);
        if (mensaje.destino() != nodoId || !nodos.contains(mensaje.origen())) {
            log.warn("Mensaje descartado: origen o destino incorrecto");
            return;
        }
        // Un mensaje descartado nunca llegó: no actualiza el reloj ni a los algoritmos.
        if (fallos.evaluar(InyectorFallos.Sentido.ENTRADA, mensaje).descartar()) {
            log.warn("FALLO_INYECTADO descarta entrada {} {} N{} -> N{}", mensaje.algoritmo(),
                    mensaje.tipo(), mensaje.origen(), nodoId);
            monitor.registrar(MonitorMensajes.DESCARTE_ENTRADA, mensaje, 0);
            return;
        }
        long actualizado = reloj.recepcion(mensaje.lamport());
        monitor.registrar(MonitorMensajes.RECEPCION, mensaje, 0);
        if (esHeartbeat(mensaje)) {
            log.debug("RECEPCION HEARTBEAT N{} -> N{}", mensaje.origen(), nodoId);
        } else {
            log.info("RECEPCION {} {} N{} -> N{} op={} lamportRemoto={} lamportLocal={}",
                    mensaje.algoritmo(), mensaje.tipo(), mensaje.origen(), nodoId,
                    mensaje.operacionId(), mensaje.lamport(), actualizado);
        }

        if (!"DIAGNOSTICO".equals(mensaje.algoritmo())) {
            eventos.publishEvent(mensaje);
            return;
        }
        if ("PING".equals(mensaje.tipo())) {
            enviar("DIAGNOSTICO", "PONG", mensaje.origen(), mensaje.operacionId(),
                    0L, "", Map.of());
        } else if ("PONG".equals(mensaje.tipo())) {
            pruebas.computeIfPresent(mensaje.operacionId(), (id, prueba) ->
                    prueba.destino() == mensaje.origen()
                            ? new Prueba(prueba.destino(), "CONFIRMADO") : prueba);
        }
    }
}
