package ec.edu.inventario.nodo.api;

import ec.edu.inventario.nodo.inventario.SolicitudVenta;
import ec.edu.inventario.nodo.exclusionmutua.centralizado.CentralizadoService;
import ec.edu.inventario.nodo.exclusionmutua.centralizado.TablaPermisos;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@RestController
@ConditionalOnProperty(name = "cluster.mutex-algorithm", havingValue = "CENTRALIZADO", matchIfMissing = true)
@RequestMapping("/api/centralizado")
public class CentralizadoController {
    private final CentralizadoService service;

    public record SolicitudPrueba(String recurso, int duracionMs) {}

    public CentralizadoController(CentralizadoService service) {
        this.service = service;
    }

    @PostMapping("/solicitudes")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public CentralizadoService.EstadoOperacion solicitar(@RequestBody SolicitudPrueba solicitud) {
        try {
            return service.solicitar(solicitud.recurso(), solicitud.duracionMs());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @PostMapping("/ventas")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public CentralizadoService.EstadoOperacion venta(@RequestBody SolicitudVenta solicitud) {
        try {
            return service.solicitarVenta(solicitud);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @PostMapping("/pruebas/reanudar/{id}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public CentralizadoService.EstadoOperacion reanudar(@PathVariable("id") UUID id) {
        try {
            return service.reanudarPrueba(id);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        }
    }

    @GetMapping("/solicitudes/{id}")
    public CentralizadoService.EstadoOperacion estado(@PathVariable("id") UUID id) {
        return service.estado(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Operacion desconocida"));
    }

    @GetMapping("/auditoria")
    public List<TablaPermisos.Evento> auditoria(@RequestParam("recurso") String recurso) {
        try {
            return service.auditoria(recurso);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        }
    }
}
