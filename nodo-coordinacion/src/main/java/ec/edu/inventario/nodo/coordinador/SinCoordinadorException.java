package ec.edu.inventario.nodo.coordinador;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** No se admiten operaciones nuevas mientras se elige un coordinador (HTTP 503). */
public class SinCoordinadorException extends ResponseStatusException {
    public SinCoordinadorException() {
        super(HttpStatus.SERVICE_UNAVAILABLE, "Eleccion de coordinador en curso; reintentar");
    }
}
