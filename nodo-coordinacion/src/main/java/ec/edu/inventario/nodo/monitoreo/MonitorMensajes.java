package ec.edu.inventario.nodo.monitoreo;

import com.fasterxml.jackson.databind.ObjectMapper;
import ec.edu.inventario.nodo.mensajeria.Mensaje;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Copia de los mensajes para el panel, en un exchange aparte. El panel usa su
 * propia cola temporal y no compite por las colas inventario.nodo.i.
 */
@Component
public class MonitorMensajes {
    private static final Logger log = LoggerFactory.getLogger(MonitorMensajes.class);
    public static final String ENVIO = "ENVIO";
    public static final String RECEPCION = "RECEPCION";
    public static final String RETRASO = "RETRASO";
    public static final String DESCARTE_SALIDA = "DESCARTE_SALIDA";
    public static final String DESCARTE_ENTRADA = "DESCARTE_ENTRADA";
    private static final int MAX = 1000;

    public record Evento(String evento, int nodo, long instanteMs, UUID id, UUID operacionId,
                         String algoritmo, String tipo, int origen, int destino, long lamport,
                         long epoca, String recurso, int retrasoMs) {}

    private final RabbitTemplate rabbit;
    private final ObjectMapper json;
    private final String exchange;
    private final int nodoId;
    private final Deque<Evento> recientes = new ArrayDeque<>();

    public MonitorMensajes(RabbitTemplate rabbit, ObjectMapper json,
                           @Value("${cluster.monitor-exchange}") String exchange,
                           @Value("${cluster.node-id}") int nodoId) {
        this.rabbit = rabbit;
        this.json = json;
        this.exchange = exchange;
        this.nodoId = nodoId;
    }

    public void registrar(String evento, Mensaje m, int retrasoMs) {
        Evento e = new Evento(evento, nodoId, System.currentTimeMillis(), m.id(), m.operacionId(),
                m.algoritmo(), m.tipo(), m.origen(), m.destino(), m.lamport(), m.epoca(), m.recurso(), retrasoMs);
        if (!"HEARTBEAT".equals(m.tipo())) {
            synchronized (recientes) {
                recientes.addLast(e);
                if (recientes.size() > MAX) recientes.removeFirst();
            }
        }
        try {
            rabbit.convertAndSend(exchange, evento + "." + m.algoritmo() + "." + m.tipo(),
                    json.writeValueAsString(e));
        } catch (Exception ex) {
            // La observación nunca debe interrumpir un protocolo.
            log.debug("Evento de monitoreo no publicado: {}", ex.toString());
        }
    }

    /** Últimos mensajes de este nodo, sin heartbeats. */
    public List<Evento> recientes(long desdeMs, String algoritmo) {
        synchronized (recientes) {
            return recientes.stream().filter(e -> e.instanteMs() >= desdeMs)
                    .filter(e -> algoritmo == null || algoritmo.equals(e.algoritmo())).toList();
        }
    }
}
