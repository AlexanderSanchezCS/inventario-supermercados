package ec.edu.inventario.nodo.api;

import ec.edu.inventario.nodo.mensajeria.MensajeriaService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class NodoController {
    private final MensajeriaService mensajes;

    public NodoController(MensajeriaService mensajes) {
        this.mensajes = mensajes;
    }

    @GetMapping("/nodo")
    public Map<String, Object> estadoNodo() {
        return Map.of("nodoId", mensajes.nodoId(), "nodos", mensajes.nodos(),
                "lamport", mensajes.reloj());
    }

    @PostMapping("/ping/{destino}")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, Object> ping(@PathVariable("destino") int destino) {
        try {
            return Map.of("operacionId", mensajes.probar(destino), "destino", destino);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @GetMapping("/ping/{operacionId}")
    public Map<String, Object> estadoPing(@PathVariable("operacionId") UUID operacionId) {
        String estado = mensajes.estado(operacionId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Operacion desconocida"));
        return Map.of("operacionId", operacionId, "estado", estado);
    }
}
