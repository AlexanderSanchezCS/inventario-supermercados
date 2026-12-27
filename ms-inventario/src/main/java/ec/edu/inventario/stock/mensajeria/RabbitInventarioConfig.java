package ec.edu.inventario.stock.mensajeria;

import org.springframework.amqp.core.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitInventarioConfig {
    @Bean DirectExchange inventarioEscrituras() {
        return new DirectExchange("inventario.escrituras", true, false);
    }

    @Bean Queue inventarioVentas() {
        return QueueBuilder.durable("inventario.ventas").build();
    }

    @Bean Binding inventarioBinding(Queue inventarioVentas, DirectExchange inventarioEscrituras) {
        return BindingBuilder.bind(inventarioVentas).to(inventarioEscrituras).with("venta.descontar");
    }
}
