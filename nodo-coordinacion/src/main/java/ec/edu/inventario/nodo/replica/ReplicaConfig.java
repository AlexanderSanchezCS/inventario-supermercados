package ec.edu.inventario.nodo.replica;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.amqp.SimpleRabbitListenerContainerFactoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ReplicaConfig {
    @Bean FanoutExchange replicaExchange() {
        return new FanoutExchange("inventario.eventos", true, false);
    }

    @Bean Queue replicaQueue(@Value("${cluster.replica-queue}") String cola) {
        return QueueBuilder.durable(cola).build();
    }

    @Bean Binding replicaBinding(@Qualifier("replicaQueue") Queue replicaQueue, FanoutExchange replicaExchange) {
        return BindingBuilder.bind(replicaQueue).to(replicaExchange);
    }

    @Bean SimpleRabbitListenerContainerFactory replicaListenerFactory(
            SimpleRabbitListenerContainerFactoryConfigurer configurer, ConnectionFactory conexion) {
        var factory = new SimpleRabbitListenerContainerFactory();
        configurer.configure(factory, conexion);
        factory.setConcurrentConsumers(1);
        factory.setMaxConcurrentConsumers(1);
        factory.setDefaultRequeueRejected(true);
        return factory;
    }
}
