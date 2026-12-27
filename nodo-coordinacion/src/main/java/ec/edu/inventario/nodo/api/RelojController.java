package ec.edu.inventario.nodo.api;

import ec.edu.inventario.nodo.mensajeria.MensajeriaService;
import ec.edu.inventario.nodo.relojes.RelojVirtual;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class RelojController {
    private final MensajeriaService mensajes;
    private final RelojVirtual reloj;

    public RelojController(MensajeriaService mensajes, RelojVirtual reloj) {
        this.mensajes = mensajes;
        this.reloj = reloj;
    }

    /** Estado del reloj físico virtual y del reloj lógico del nodo. */
    @GetMapping("/reloj")
    public Map<String, Object> estadoReloj() {
        long horaVirtual = reloj.ahora();
        return Map.of("nodoId", mensajes.nodoId(),
                "horaVirtualMs", horaVirtual,
                "horaVirtual", Instant.ofEpochMilli(horaVirtual).toString(),
                "desfaseMs", reloj.desfase(),
                "desfaseInicialMs", reloj.desfaseInicial(),
                "lamport", mensajes.reloj());
    }
}
