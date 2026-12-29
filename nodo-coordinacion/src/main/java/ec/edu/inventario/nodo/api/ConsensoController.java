package ec.edu.inventario.nodo.api;

import ec.edu.inventario.nodo.consenso.om1.EstadoOM1;
import ec.edu.inventario.nodo.consenso.om1.OM1Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/consenso")
public class ConsensoController {
    private final OM1Service service;

    public record Propuesta(String recurso, int ajuste) {}

    public ConsensoController(OM1Service service) {
        this.service = service;
    }

    /** Solo en el coordinador: {"recurso": "SKU-001:S1", "ajuste": -3}; ajuste entre -1 y -1000. */
    @PostMapping("/ajustes")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public EstadoOM1.Vista proponer(@RequestBody Propuesta propuesta) {
        try {
            return service.proponer(propuesta.recurso(), propuesta.ajuste());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /** Lo que recibió y decidió este nodo en una ronda. */
    @GetMapping("/ajustes/{id}")
    public EstadoOM1.Vista ronda(@PathVariable("id") UUID id) {
        return service.ronda(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Ronda desconocida en este nodo"));
    }

    /** PUT /api/consenso/traidor?activo=true convierte este nodo en bizantino. */
    @PutMapping("/traidor")
    public Map<String, Object> traidor(@RequestParam("activo") boolean activo) {
        return Map.of("comportamiento", service.cambiarComportamiento(activo).name());
    }
}