package ec.edu.inventario.nodo.api;

import ec.edu.inventario.nodo.fallos.InyectorFallos;
import ec.edu.inventario.nodo.monitoreo.MonitorMensajes;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/** Inyección de fallos y registro de mensajes. Solo para ensayos locales. */
@RestController
@RequestMapping("/api")
public class FallosController {
    public record NuevaRegla(InyectorFallos.Accion accion, InyectorFallos.Sentido sentido,
                             Integer origen, Integer destino, String algoritmo, String tipo,
                             Double probabilidad, Integer retrasoMs) {}

    private final InyectorFallos fallos;
    private final MonitorMensajes monitor;

    public FallosController(InyectorFallos fallos, MonitorMensajes monitor) {
        this.fallos = fallos;
        this.monitor = monitor;
    }

    @GetMapping("/fallos")
    public List<InyectorFallos.Regla> reglas() {
        return fallos.reglas();
    }

    @PostMapping("/fallos")
    @ResponseStatus(HttpStatus.CREATED)
    public InyectorFallos.Regla agregar(@RequestBody NuevaRegla r) {
        try {
            return fallos.agregar(r.accion(), r.sentido(), r.origen(), r.destino(),
                    r.algoritmo(), r.tipo(), r.probabilidad(), r.retrasoMs());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @PostMapping("/fallos/aislar")
    @ResponseStatus(HttpStatus.CREATED)
    public InyectorFallos.Regla aislar() {
        return fallos.aislar();
    }

    @DeleteMapping("/fallos/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void quitar(@PathVariable("id") UUID id) {
        if (!fallos.quitar(id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Regla desconocida");
    }

    @DeleteMapping("/fallos")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void limpiar() {
        fallos.limpiar();
    }

    @GetMapping("/mensajes")
    public List<MonitorMensajes.Evento> mensajes(@RequestParam(name = "desdeMs", defaultValue = "0") long desdeMs,
                                                 @RequestParam(name = "algoritmo", required = false) String algoritmo) {
        return monitor.recientes(desdeMs, algoritmo);
    }
}
