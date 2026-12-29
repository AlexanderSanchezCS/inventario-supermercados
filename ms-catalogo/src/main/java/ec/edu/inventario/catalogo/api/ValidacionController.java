package ec.edu.inventario.catalogo.api;

import ec.edu.inventario.catalogo.modelo.Validacion;
import ec.edu.inventario.catalogo.service.CatalogoService;
import org.springframework.web.bind.annotation.*;

/** Consulta previa a una venta, pensada para el gateway o ms-ventas. */
@RestController
@RequestMapping("/api/catalogo/validar")
public class ValidacionController {
    private final CatalogoService catalogo;

    public ValidacionController(CatalogoService catalogo) {
        this.catalogo = catalogo;
    }

    /** Siempre 200 con valido=true/false; 400 solo si algún ID tiene formato inválido. */
    @GetMapping("/{productoId}/{sucursalId}")
    public Validacion validar(@PathVariable("productoId") String productoId,
                              @PathVariable("sucursalId") String sucursalId) {
        return catalogo.validar(productoId, sucursalId);
    }
}
