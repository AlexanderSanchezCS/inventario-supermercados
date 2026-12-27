package ec.edu.inventario.nodo.config;

import org.springframework.amqp.core.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitConfig {
    @Bean
    public DirectExchange nodosExchange(@Value("${cluster.exchange}") String exchange) {
        return new DirectExchange(exchange, true, false);
    }

    @Bean
    public Queue nodoQueue(@Value("${cluster.queue}") String queue) {
        return QueueBuilder.durable(queue).build();
    }

    @Bean
    public Binding nodoBinding(@Qualifier("nodoQueue") Queue nodoQueue, DirectExchange nodosExchange,
                               @Value("${cluster.node-id}") int nodeId) {
        return BindingBuilder.bind(nodoQueue).to(nodosExchange).with("nodo." + nodeId);
    }
}
