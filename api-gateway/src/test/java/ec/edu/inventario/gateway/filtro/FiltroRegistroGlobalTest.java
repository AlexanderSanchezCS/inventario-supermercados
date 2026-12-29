package ec.edu.inventario.gateway.filtro;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.ConnectException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FiltroRegistroGlobalTest {
    @Test
    void responde503ConJsonCuandoNoHayConexionAlDestino() {
        var intercambio = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/catalogo/productos").build());
        var filtro = new FiltroRegistroGlobal();

        filtro.filter(intercambio, ignorado -> Mono.error(new ConnectException("destino fuera de servicio")))
                .block();

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, intercambio.getResponse().getStatusCode());
        assertTrue(intercambio.getResponse().getHeaders().getContentType()
                .isCompatibleWith(MediaType.APPLICATION_JSON));
        assertTrue(intercambio.getResponse().getBodyAsString().block().contains("Servicio no disponible"));
    }
}
