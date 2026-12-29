package ec.edu.inventario.nodo.api;

import ec.edu.inventario.nodo.eleccion.ServicioEleccion;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/eleccion")
@ConditionalOnExpression("'${cluster.election-algorithm}' != 'FIJO'")
public class EleccionController {
    private final ServicioEleccion eleccion;

    public EleccionController(ServicioEleccion eleccion) {
        this.eleccion = eleccion;
    }

    @GetMapping
    public ServicioEleccion.EstadoEleccion estado() {
        return eleccion.estado();
    }

    @PostMapping("/iniciar")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ServicioEleccion.EstadoEleccion iniciar() {
        eleccion.iniciarManual();
        return eleccion.estado();
    }
}
