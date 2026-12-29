package ec.edu.inventario.ventas.service;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
public class ConfiguracionClientes {
    @Bean
    RestClient restClient() {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(500))
                .build();
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(http);
        fabrica.setReadTimeout(Duration.ofMillis(800));
        return RestClient.builder().requestFactory(fabrica).build();
    }

    @Bean
    SelectorNodo selectorNodo(ClienteNodos clientes) {
        return new SelectorNodoPorTurnos(clientes.nodos(), clientes::disponible);
    }
}
