package ec.edu.inventario.nodo.api;

import ec.edu.inventario.nodo.replica.ReplicaService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.UUID;

@RestController
@RequestMapping("/api/replica")
public class ReplicaController {
    private final ReplicaService replica;

    public ReplicaController(ReplicaService replica) {
        this.replica = replica;
    }

    @GetMapping("/stock/{producto}/{sucursal}")
    public ReplicaService.StockReplica stock(@PathVariable("producto") String producto,
                                              @PathVariable("sucursal") String sucursal) {
        try {
            return replica.consultar(producto, sucursal).orElseThrow(() ->
                    new ResponseStatusException(HttpStatus.NOT_FOUND, "Replica aun sin datos"));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @GetMapping("/eventos/{id}")
    public ReplicaService.EventoProcesado evento(@PathVariable("id") UUID id) {
        return replica.consultarEvento(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Evento aun no recibido"));
    }
}
