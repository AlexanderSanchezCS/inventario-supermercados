package ec.edu.inventario.nodo.inventario;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/** RPC RabbitMQ a ms-inventario. Si no hay respuesta cierta, no autoriza liberar el permiso. */
@Component
public class InventarioClient {
    private record ComandoVenta(UUID ventaId, UUID permisoId, int nodo, String algoritmo, Integer coordinadorId,
                                long epoca, String productoId, String sucursalId, int cantidad) {}
    private final RabbitTemplate rabbit;
    private final ObjectMapper json;

    public InventarioClient(RabbitTemplate rabbit, ObjectMapper json) {
        this.rabbit = rabbit;
        this.json = json;
    }

    public ResultadoVenta descontar(VentaSolicitada venta, UUID permisoId, int nodo,
                                     String algoritmo, long epoca, String recurso) {
        return descontar(venta, permisoId, nodo, algoritmo, null, epoca, recurso);
    }

    public ResultadoVenta descontar(VentaSolicitada venta, UUID permisoId, int nodo,
                                     String algoritmo, Integer coordinadorId, long epoca, String recurso) {
        String[] partes = recurso.split(":", -1);
        if (partes.length != 2) throw new IllegalArgumentException("Recurso invalido");
        ComandoVenta cmd = new ComandoVenta(venta.ventaId(), permisoId, nodo, algoritmo,
                coordinadorId, epoca, partes[0], partes[1], venta.cantidad());
        try {
            Object respuesta = rabbit.convertSendAndReceive("inventario.escrituras",
                    "venta.descontar", json.writeValueAsString(cmd));
            if (!(respuesta instanceof String texto)) {
                throw new IllegalStateException("Respuesta de inventario no confirmada");
            }
            ResultadoVenta r = json.readValue(texto, ResultadoVenta.class);
            if (!venta.ventaId().equals(r.ventaId()) || !permisoId.equals(r.permisoId())
                    || r.estado() == null
                    || !Set.of("CONFIRMADA", "SIN_STOCK", "NO_EXISTE", "ID_REUTILIZADO", "PERMISO_INVALIDO").contains(r.estado())) {
                throw new IllegalStateException("Respuesta de inventario inconsistente");
            }
            return r;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo interpretar la respuesta de inventario", e);
        }
    }
}
