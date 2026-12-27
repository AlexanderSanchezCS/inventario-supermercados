package ec.edu.inventario.nodo.mensajeria;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.context.ApplicationEventPublisher;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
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

    private record Prueba(int destino, String estado) {}
    private final Map<UUID, Prueba> pruebas = new ConcurrentHashMap<>();

    public MensajeriaService(@Value("${cluster.node-id}") int nodoId,
                            @Value("${cluster.nodes}") String nodos,
                            @Value("${cluster.exchange}") String exchange,
                            RabbitTemplate rabbit, ObjectMapper json, RelojLogico reloj,
                            ApplicationEventPublisher eventos) {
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
        if (!nodos.contains(destino)) {
            throw new IllegalArgumentException("Nodo destino desconocido: " + destino);
        }
        Mensaje mensaje = new Mensaje(UUID.randomUUID(), operacionId, algoritmo, tipo,
                nodoId, destino, reloj.envio(), epoca, recurso, datos);
        try {
            String cuerpo = json.writeValueAsString(mensaje);
            rabbit.convertAndSend(exchange, "nodo." + destino, cuerpo);
            log.info("ENVIO {} {} N{} -> N{} op={} lamport={}", algoritmo, tipo,
                    nodoId, destino, operacionId, mensaje.lamport());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Error al serializar mensaje", e);
        }
    }

    @RabbitListener(queues = "${cluster.queue}")
    public void recibir(String cuerpo) throws JsonProcessingException {
        Mensaje mensaje = json.readValue(cuerpo, Mensaje.class);
        if (mensaje.destino() != nodoId || !nodos.contains(mensaje.origen())) {
            log.warn("Mensaje descartado: origen o destino incorrecto");
            return;
        }
        long actualizado = reloj.recepcion(mensaje.lamport());
        log.info("RECEPCION {} {} N{} -> N{} op={} lamportRemoto={} lamportLocal={}",
                mensaje.algoritmo(), mensaje.tipo(), mensaje.origen(), nodoId,
                mensaje.operacionId(), mensaje.lamport(), actualizado);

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
