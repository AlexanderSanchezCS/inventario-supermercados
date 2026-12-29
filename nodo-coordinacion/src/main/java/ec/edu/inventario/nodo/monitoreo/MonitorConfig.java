package ec.edu.inventario.nodo.monitoreo;

import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MonitorConfig {
    @Bean
    public TopicExchange monitorExchange(@Value("${cluster.monitor-exchange}") String exchange) {
        return new TopicExchange(exchange, true, false);
    }
}
