package ec.edu.inventario.nodo.api;

import ec.edu.inventario.nodo.inventario.SolicitudVenta;
import ec.edu.inventario.nodo.exclusionmutua.tokenring.TokenRingService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/token-ring")
@ConditionalOnProperty(name = "cluster.mutex-algorithm", havingValue = "TOKEN_RING")
public class TokenRingController {
    private final TokenRingService service;
    public record SolicitudPrueba(String recurso, int duracionMs) {}

    public TokenRingController(TokenRingService service) {
        this.service = service;
    }

    @PostMapping("/solicitudes")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public TokenRingService.EstadoOperacion solicitar(@RequestBody SolicitudPrueba solicitud) {
        return service.solicitar(solicitud.recurso(), solicitud.duracionMs());
    }

    @PostMapping("/ventas")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public TokenRingService.EstadoOperacion venta(@RequestBody SolicitudVenta solicitud) {
        try {
            return service.solicitarVenta(solicitud);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @GetMapping("/solicitudes/{id}")
    public TokenRingService.EstadoOperacion estadoOperacion(@PathVariable("id") UUID id) {
        return service.estadoOperacion(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Operacion desconocida"));
    }

    @PostMapping("/iniciar")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public TokenRingService.EstadoRecurso iniciar(@RequestParam("recurso") String recurso) {
        return service.iniciar(recurso);
    }

    @PostMapping("/detener")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public TokenRingService.EstadoRecurso detener(@RequestParam("recurso") String recurso) {
        return service.detener(recurso);
    }

    @GetMapping("/estado")
    public TokenRingService.EstadoRecurso estadoRecurso(@RequestParam("recurso") String recurso) {
        return service.estadoRecurso(recurso);
    }

    @GetMapping("/auditoria")
    public List<TokenRingService.Evento> auditoria(@RequestParam("recurso") String recurso) {
        return service.auditoria(recurso);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> invalido(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> conflicto(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", e.getMessage()));
    }
}
