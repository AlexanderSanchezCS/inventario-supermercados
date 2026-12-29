package ec.edu.inventario.gateway.configuracion;

import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RutasGateway {
    @Bean
    public RouteLocator rutas(RouteLocatorBuilder constructor) {
        return constructor.routes()
                .route("catalogo", ruta -> ruta.path("/api/catalogo/**")
                        .uri("http://ms-catalogo:8080"))
                .route("inventario", ruta -> ruta.path("/api/inventario/**")
                        .uri("http://ms-inventario:8080"))
                .route("ventas", ruta -> ruta.path("/api/ventas/**")
                        .uri("http://ms-ventas:8080"))
                .route("nodo-1", ruta -> ruta.path("/api/nodos/1/**")
                        .filters(filtros -> filtros.rewritePath("/api/nodos/1/(?<resto>.*)", "/api/${resto}"))
                        .uri("http://nodo1:8080"))
                .route("nodo-2", ruta -> ruta.path("/api/nodos/2/**")
                        .filters(filtros -> filtros.rewritePath("/api/nodos/2/(?<resto>.*)", "/api/${resto}"))
                        .uri("http://nodo2:8080"))
                .route("nodo-3", ruta -> ruta.path("/api/nodos/3/**")
                        .filters(filtros -> filtros.rewritePath("/api/nodos/3/(?<resto>.*)", "/api/${resto}"))
                        .uri("http://nodo3:8080"))
                .route("nodo-4", ruta -> ruta.path("/api/nodos/4/**")
                        .filters(filtros -> filtros.rewritePath("/api/nodos/4/(?<resto>.*)", "/api/${resto}"))
                        .uri("http://nodo4:8080"))
                .build();
    }
}
