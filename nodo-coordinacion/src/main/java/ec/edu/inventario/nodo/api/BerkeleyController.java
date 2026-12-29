package ec.edu.inventario.nodo.api;

import ec.edu.inventario.nodo.relojes.BerkeleyService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/berkeley")
public class BerkeleyController {
    private final BerkeleyService service;

    public BerkeleyController(BerkeleyService service) {
        this.service = service;
    }

    /** Ronda manual; solo el coordinador puede iniciarla. */
    @PostMapping("/sincronizar")
    public BerkeleyService.UltimaRonda sincronizar() {
        if (!service.esCoordinador()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Este nodo no es el coordinador; usar N" + service.coordinadorActual());
        }
        try {
            return service.sincronizar();
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        }
    }

    @GetMapping("/ultima-ronda")
    public BerkeleyService.UltimaRonda ultimaRonda() {
        return service.ultimaRonda().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Aun no hay rondas de Berkeley en este nodo"));
    }
}
