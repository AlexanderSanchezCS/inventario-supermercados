package ec.edu.inventario.nodo.eleccion;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/** RPC por RabbitMQ a la autoridad de época de ms-inventario (fase 07). */
@Component
public class ControlEscrituraClient {
    public record Estado(long epoca, int coordinadorId, String algoritmo, boolean habilitada) {}
    public record Respuesta(boolean ok, Estado estado, String error) {}

    private final RabbitTemplate rabbit;
    private final ObjectMapper json;

    public ControlEscrituraClient(RabbitTemplate rabbit, ObjectMapper json) {
        this.rabbit = rabbit;
        this.json = json;
    }

    public Respuesta consultar() {
        return llamar("CONSULTAR", 0, null, null);
    }

    public Respuesta suspender(long epocaEsperada) {
        return llamar("SUSPENDER", epocaEsperada, null, null);
    }

    public Respuesta activar(long epocaEsperada, int coordinadorId, String algoritmo) {
        return llamar("ACTIVAR", epocaEsperada, coordinadorId, algoritmo);
    }

    private Respuesta llamar(String accion, long epoca, Integer coordinador, String algoritmo) {
        Map<String, Object> comando = new HashMap<>();
        comando.put("accion", accion);
        comando.put("epocaEsperada", epoca);
        comando.put("coordinadorId", coordinador);
        comando.put("algoritmo", algoritmo);
        try {
            Object r = rabbit.convertSendAndReceive("inventario.escrituras", "control.epoca",
                    json.writeValueAsString(comando));
            if (!(r instanceof String texto)) {
                throw new IllegalStateException("ms-inventario no respondio a " + accion);
            }
            Respuesta respuesta = json.readValue(texto, Respuesta.class);
            if (respuesta.estado() == null) throw new IllegalStateException("Respuesta de control sin estado");
            return respuesta;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Respuesta de control invalida", e);
        }
    }
}
