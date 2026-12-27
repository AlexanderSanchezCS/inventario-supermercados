package ec.edu.inventario.stock.mensajeria;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import ec.edu.inventario.stock.service.InventarioService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Service;

@Service
public class InventarioListener {
    private static final Logger log = LoggerFactory.getLogger(InventarioListener.class);
    private final ObjectMapper json;
    private final InventarioService inventario;

    public InventarioListener(ObjectMapper json, InventarioService inventario) {
        this.json = json;
        this.inventario = inventario;
    }

    @RabbitListener(queues = "inventario.ventas")
    public String descontar(String cuerpo) throws JsonProcessingException {
        ComandoVenta comando = json.readValue(cuerpo, ComandoVenta.class);
        // El método transaccional finaliza (commit) antes de responder por RabbitMQ.
        ResultadoVenta r = inventario.descontar(comando);
        log.info("VENTA {} recurso={}:{} nodo=N{} algoritmo={} resultado={} duplicada={} stock={}",
                comando.ventaId(), comando.productoId(), comando.sucursalId(), comando.nodo(),
                comando.algoritmo(), r.estado(), r.duplicada(), r.stockResultante());
        return json.writeValueAsString(r);
    }
}
