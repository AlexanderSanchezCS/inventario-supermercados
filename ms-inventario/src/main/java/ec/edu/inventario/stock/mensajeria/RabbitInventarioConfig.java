package ec.edu.inventario.stock.mensajeria;

import org.springframework.amqp.core.*;
import org.springframework.beans.factory.annotation.Qualifier;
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

    @Bean Binding inventarioBinding(@Qualifier("inventarioVentas") Queue inventarioVentas, DirectExchange inventarioEscrituras) {
        return BindingBuilder.bind(inventarioVentas).to(inventarioEscrituras).with("venta.descontar");
    }

    @Bean Queue inventarioControl() {
        return QueueBuilder.durable("inventario.control").build();
    }

    @Bean Binding controlBinding(@Qualifier("inventarioControl") Queue inventarioControl, DirectExchange inventarioEscrituras) {
        return BindingBuilder.bind(inventarioControl).to(inventarioEscrituras).with("control.epoca");
    }
}
