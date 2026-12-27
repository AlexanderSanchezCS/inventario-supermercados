package ec.edu.inventario.stock.api;

import ec.edu.inventario.stock.service.InventarioService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api/inventario")
public class InventarioController {
    public record StockInicial(String productoId, String sucursalId, int stock) {}
    private final InventarioService inventario;

    public InventarioController(InventarioService inventario) {
        this.inventario = inventario;
    }

    // Solo para preparar escenarios con productos ficticios; no modifica stock existente.
    @PostMapping("/pruebas/stock")
    @ResponseStatus(HttpStatus.CREATED)
    public InventarioService.Stock crear(@RequestBody StockInicial stock) {
        return inventario.crearStock(stock.productoId(), stock.sucursalId(), stock.stock());
    }

    @GetMapping("/stock/{producto}/{sucursal}")
    public InventarioService.Stock consultar(@PathVariable("producto") String producto,
                                             @PathVariable("sucursal") String sucursal) {
        return inventario.consultar(producto, sucursal).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Stock inexistente"));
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
