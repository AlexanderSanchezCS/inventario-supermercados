package ec.edu.inventario.ventas.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

@Component
public class ClienteNodos {
    private static final Logger log = LoggerFactory.getLogger(ClienteNodos.class);
    private final RestClient rest;
    private final Map<Integer, String> urls;

    public record SolicitudVentaNodo(String recurso, UUID ventaId, int cantidad,
                                     boolean pausarAntesDeInventario) {}

    public ClienteNodos(RestClient rest,
                        @Value("${NODOS_URL:http://localhost:8081,http://localhost:8082,http://localhost:8083,http://localhost:8084}")
                        String nodosUrl) {
        this.rest = rest;
        List<String> bases = Arrays.stream(nodosUrl.split(","))
                .map(String::trim).filter(url -> !url.isEmpty())
                .map(url -> url.replaceAll("/+$", "")).toList();
        this.urls = IntStream.range(0, bases.size()).boxed()
                .collect(LinkedHashMap::new, (mapa, indice) -> mapa.put(indice + 1, bases.get(indice)),
                        LinkedHashMap::putAll);
    }

    public List<Integer> nodos() {
        return urls.keySet().stream().sorted().toList();
    }

    public boolean configurado(int nodo) {
        return urls.containsKey(nodo);
    }

    public boolean disponible(int nodo) {
        try {
            rest.get().uri(url(nodo) + "/api/nodo").retrieve().toBodilessEntity();
            return true;
        } catch (RestClientException e) {
            log.debug("N{} no responde a /api/nodo: {}", nodo, e.getMessage());
            return false;
        }
    }

    public EstadoOperacionNodo solicitar(int nodo, UUID ventaId, String recurso, int cantidad) {
        return rest.post().uri(url(nodo) + "/api/centralizado/ventas")
                .body(new SolicitudVentaNodo(recurso, ventaId, cantidad, false))
                .retrieve().body(EstadoOperacionNodo.class);
    }

    public EstadoOperacionNodo consultar(int nodo, UUID operacionId) {
        return rest.get().uri(url(nodo) + "/api/centralizado/solicitudes/{id}", operacionId)
                .retrieve().body(EstadoOperacionNodo.class);
    }

    private String url(int nodo) {
        String base = urls.get(nodo);
        if (base == null) throw new IllegalArgumentException("Nodo no configurado: " + nodo);
        return base;
    }
}
