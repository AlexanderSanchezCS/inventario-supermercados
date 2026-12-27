package ec.edu.inventario.stock.api;

import ec.edu.inventario.stock.service.ControlEscrituraService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

/** Control local de ensayos; no sustituye a Bully ni autoriza elecciones arbitrarias. */
@RestController
@RequestMapping("/api/inventario/control")
public class ControlEscrituraController {
    public record Suspender(long epocaEsperada) {}
    public record Activar(long epocaEsperada, int coordinadorId, String algoritmo) {}
    private final ControlEscrituraService control;

    public ControlEscrituraController(ControlEscrituraService control) {
        this.control = control;
    }

    @GetMapping
    public ControlEscrituraService.Estado estado() {
        return control.estado();
    }

    @PostMapping("/suspender")
    public ControlEscrituraService.Estado suspender(@RequestBody Suspender solicitud) {
        return control.suspender(solicitud.epocaEsperada());
    }

    @PostMapping("/activar")
    public ControlEscrituraService.Estado activar(@RequestBody Activar solicitud) {
        return control.activar(solicitud.epocaEsperada(), solicitud.coordinadorId(), solicitud.algoritmo());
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
