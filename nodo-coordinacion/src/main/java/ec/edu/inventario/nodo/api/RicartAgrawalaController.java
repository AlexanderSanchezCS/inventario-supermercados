package ec.edu.inventario.nodo.api;

import ec.edu.inventario.nodo.inventario.SolicitudVenta;
import ec.edu.inventario.nodo.exclusionmutua.ricartagrawala.RicartAgrawalaService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/ricart-agrawala")
@ConditionalOnProperty(name = "cluster.mutex-algorithm", havingValue = "RICART_AGRAWALA")
public class RicartAgrawalaController {
    private final RicartAgrawalaService service;

    public record SolicitudPrueba(String recurso, int duracionMs) {}

    public RicartAgrawalaController(RicartAgrawalaService service) {
        this.service = service;
    }

    @PostMapping("/solicitudes")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public RicartAgrawalaService.EstadoOperacion solicitar(@RequestBody SolicitudPrueba solicitud) {
        try {
            return service.solicitar(solicitud.recurso(), solicitud.duracionMs());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @PostMapping("/ventas")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public RicartAgrawalaService.EstadoOperacion venta(@RequestBody SolicitudVenta solicitud) {
        try {
            return service.solicitarVenta(solicitud);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @GetMapping("/solicitudes/{id}")
    public RicartAgrawalaService.EstadoOperacion estado(@PathVariable("id") UUID id) {
        return service.estado(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Operacion desconocida"));
    }

    @GetMapping("/auditoria")
    public List<RicartAgrawalaService.Evento> auditoria(@RequestParam("recurso") String recurso) {
        try {
            return service.auditoria(recurso);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }
}
