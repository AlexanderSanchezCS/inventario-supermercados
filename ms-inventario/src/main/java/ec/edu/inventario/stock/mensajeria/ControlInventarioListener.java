package ec.edu.inventario.stock.mensajeria;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import ec.edu.inventario.stock.service.ControlEscrituraService;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Service;

/** RPC para integrar el control de época con el algoritmo de elección posteriormente. */
@Service
public class ControlInventarioListener {
    public record Comando(String accion, long epocaEsperada, Integer coordinadorId, String algoritmo) {}
    public record Respuesta(boolean ok, ControlEscrituraService.Estado estado, String error) {}
    private final ObjectMapper json;
    private final ControlEscrituraService control;

    public ControlInventarioListener(ObjectMapper json, ControlEscrituraService control) {
        this.json = json;
        this.control = control;
    }

    @RabbitListener(queues = "inventario.control")
    public String recibir(String cuerpo) throws JsonProcessingException {
        Comando cmd = json.readValue(cuerpo, Comando.class);
        Respuesta respuesta;
        try {
            if (cmd.accion() == null) throw new IllegalArgumentException("Accion requerida");
            ControlEscrituraService.Estado estado = switch (cmd.accion()) {
                case "CONSULTAR" -> control.estado();
                case "SUSPENDER" -> control.suspender(cmd.epocaEsperada());
                case "ACTIVAR" -> {
                    if (cmd.coordinadorId() == null) throw new IllegalArgumentException("Coordinador requerido");
                    yield control.activar(cmd.epocaEsperada(), cmd.coordinadorId(), cmd.algoritmo());
                }
                default -> throw new IllegalArgumentException("Accion desconocida");
            };
            respuesta = new Respuesta(true, estado, null);
        } catch (IllegalArgumentException | IllegalStateException e) {
            respuesta = new Respuesta(false, control.estado(), e.getMessage());
        }
        return json.writeValueAsString(respuesta);
    }
}
