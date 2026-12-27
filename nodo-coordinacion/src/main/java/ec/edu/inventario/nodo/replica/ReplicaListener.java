package ec.edu.inventario.nodo.replica;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class ReplicaListener {
    private final ObjectMapper json;
    private final ReplicaService replica;

    public ReplicaListener(ObjectMapper json, ReplicaService replica) {
        this.json = json;
        this.replica = replica;
    }

    @RabbitListener(queues = "${cluster.replica-queue}", containerFactory = "replicaListenerFactory")
    public void recibir(String cuerpo) {
        try {
            EventoInventario evento = json.readValue(cuerpo, EventoInventario.class);
            // El mensaje se confirma por el contenedor al terminar la transacción.
            replica.aplicar(evento);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new AmqpRejectAndDontRequeueException("Evento de inventario mal formado", e);
        }
        // Una excepción de base de datos se devuelve a RabbitMQ para su reentrega.
    }
}
