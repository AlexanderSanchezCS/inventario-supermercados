package ec.edu.inventario.stock.api;

import ec.edu.inventario.stock.outbox.OutboxService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/inventario")
public class OutboxController {
    private final OutboxService outbox;

    public OutboxController(OutboxService outbox) {
        this.outbox = outbox;
    }

    @GetMapping("/outbox/{producto}/{sucursal}")
    public List<OutboxService.EstadoEvento> consultar(@PathVariable("producto") String producto,
                                                       @PathVariable("sucursal") String sucursal) {
        return outbox.consultar(producto, sucursal);
    }

    @PostMapping("/pruebas/outbox/{id}/republicar")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void republicar(@PathVariable("id") UUID id) {
        try {
            outbox.republicar(id);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        }
    }
}
